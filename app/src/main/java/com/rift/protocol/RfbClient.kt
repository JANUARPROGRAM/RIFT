package com.rift.protocol

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Klien RFB 3.3/3.7/3.8 (RFC 6143) di atas stream blocking. Murni JVM: tidak mengenal soket,
 * UI, maupun rendering, sehingga dapat diuji tanpa perangkat.
 *
 * Pemakaian: [handshake] sekali, lalu [runLoop] pada thread khusus. Metode kirim
 * ([requestUpdate], [sendKeyEvent], [sendPointerEvent], [sendClientCutText]) aman dipanggil
 * dari thread lain. [close] dapat dipanggil dari thread mana pun untuk menghentikan [runLoop].
 */
class RfbClient(
    private val rawInput: InputStream,
    private val rawOutput: OutputStream,
    private val config: RfbConfig,
    private val listener: RfbListener,
) : Closeable {

    private val input = DataInputStream(BufferedInputStream(rawInput, INPUT_BUFFER_BYTES))
    private val output = DataOutputStream(BufferedOutputStream(rawOutput, OUTPUT_BUFFER_BYTES))
    private val writeLock = Any()

    @Volatile private var closed = false
    @Volatile private var fbWidth = 0
    @Volatile private var fbHeight = 0

    private var band = ByteArray(0)
    private val scratch = ByteArray(SCRATCH_BYTES)
    private val advertised = config.encodings.toSet()
    private val hextile = HextileDecoder(input, listener)
    private val zrle = ZrleDecoder(input, listener)

    // ---------------------------------------------------------------- handshake

    /** Handshake lengkap sampai pesan SetPixelFormat dan SetEncodings terkirim. */
    fun handshake(): ServerInfo = guardEof {
        val serverVersion = RfbVersion.parse(readBytes(RfbVersion.WIRE_SIZE))
        val version = serverVersion.negotiated()
        send { it.write(version.toWire()) }

        val securityType = negotiateSecurity(version)
        authenticate(version, securityType)

        send { it.writeByte(if (config.shared) 1 else 0) } // ClientInit
        val info = readServerInit(version, securityType)
        fbWidth = info.width
        fbHeight = info.height

        send {
            it.writeByte(MSG_SET_PIXEL_FORMAT)
            it.write(ByteArray(3))
            PixelFormat.RGBX8888.writeTo(it)
            it.writeByte(MSG_SET_ENCODINGS)
            it.writeByte(0)
            it.writeShort(config.encodings.size)
            config.encodings.forEach { enc -> it.writeInt(enc) }
        }
        info
    }

    private fun negotiateSecurity(version: RfbVersion): Int {
        if (version == RfbVersion.V3_3) {
            return when (val type = input.readInt()) {
                0 -> throw RfbException.ServerRejected(readReason())
                SECURITY_NONE -> type
                SECURITY_VNC -> {
                    if (config.password == null) throw RfbException.AuthenticationRequired()
                    type
                }
                else -> throw RfbException.UnsupportedSecurity(listOf(type))
            }
        }
        val count = input.readUnsignedByte()
        if (count == 0) throw RfbException.ServerRejected(readReason())
        val offered = readBytes(count).map { it.toInt() and 0xFF }
        val chosen = when {
            SECURITY_VNC in offered && config.password != null -> SECURITY_VNC
            SECURITY_NONE in offered -> SECURITY_NONE
            SECURITY_VNC in offered -> throw RfbException.AuthenticationRequired()
            else -> throw RfbException.UnsupportedSecurity(offered)
        }
        send { it.writeByte(chosen) }
        return chosen
    }

    private fun authenticate(version: RfbVersion, securityType: Int) {
        if (securityType == SECURITY_VNC) {
            val challenge = readBytes(VncAuth.CHALLENGE_SIZE)
            val response = VncAuth.response(challenge, checkNotNull(config.password))
            send { it.write(response) }
        }
        // RFB 3.8 selalu mengirim SecurityResult; 3.3/3.7 hanya bila bukan tipe None.
        if (version == RfbVersion.V3_8 || securityType != SECURITY_NONE) {
            when (input.readInt()) {
                0 -> Unit
                1 -> throw RfbException.AuthenticationFailed(if (version == RfbVersion.V3_8) readReason() else null)
                else -> throw RfbException.ProtocolViolation("SecurityResult tidak valid")
            }
        }
    }

    private fun readServerInit(version: RfbVersion, securityType: Int): ServerInfo {
        val width = input.readUnsignedShort()
        val height = input.readUnsignedShort()
        val pixelFormat = PixelFormat.readFrom(input)
        val name = readText(MAX_NAME_BYTES, "nama desktop")
        if (width == 0 || height == 0) throw RfbException.ProtocolViolation("Ukuran desktop nol")
        return ServerInfo(version, securityType, name, width, height, pixelFormat)
    }

    // ---------------------------------------------------------------- loop

    /**
     * Membaca pesan server sampai koneksi berakhir. Kembali normal hanya bila [close] dipanggil.
     * @throws RfbException pelanggaran protokol atau server menutup koneksi.
     * @throws IOException kegagalan soket.
     */
    fun runLoop() {
        try {
            if (config.autoRequestUpdates) requestUpdate(incremental = false)
            while (!closed) {
                when (val type = input.read()) {
                    -1 -> {
                        if (closed) return
                        throw RfbException.ConnectionClosed()
                    }
                    MSG_FRAMEBUFFER_UPDATE -> readFramebufferUpdate()
                    MSG_SET_COLOUR_MAP_ENTRIES ->
                        throw RfbException.Unsupported("Server memakai colour map; RIFT meminta true colour")
                    MSG_BELL -> listener.onBell()
                    MSG_SERVER_CUT_TEXT -> readServerCutText()
                    else -> throw RfbException.ProtocolViolation("Tipe pesan server tidak dikenal: $type")
                }
            }
        } catch (e: EOFException) {
            if (!closed) throw RfbException.ConnectionClosed(e)
        } catch (e: IOException) {
            if (!closed) throw e
        } finally {
            zrle.release()
        }
    }

    private fun readFramebufferUpdate() {
        input.readUnsignedByte() // padding
        val count = input.readUnsignedShort()
        listener.onUpdateStart(count)
        var resized = false
        repeat(count) {
            val x = input.readUnsignedShort()
            val y = input.readUnsignedShort()
            val w = input.readUnsignedShort()
            val h = input.readUnsignedShort()
            val encoding = input.readInt()
            if (encoding !in advertised) {
                throw RfbException.ProtocolViolation("Encoding tidak dinegosiasikan: $encoding")
            }
            when (encoding) {
                RfbEncoding.RAW -> readRaw(x, y, w, h)
                RfbEncoding.COPY_RECT -> readCopyRect(x, y, w, h)
                RfbEncoding.HEXTILE -> {
                    checkInside(x, y, w, h, "Hextile")
                    hextile.decode(x, y, w, h)
                }
                RfbEncoding.ZRLE -> {
                    checkInside(x, y, w, h, "ZRLE")
                    zrle.decode(x, y, w, h)
                }
                RfbEncoding.CURSOR -> readCursor(x, y, w, h)
                RfbEncoding.DESKTOP_SIZE -> {
                    if (w == 0 || h == 0) throw RfbException.ProtocolViolation("DesktopSize dengan ukuran nol")
                    fbWidth = w
                    fbHeight = h
                    resized = true
                    listener.onDesktopSize(w, h)
                }
                else -> throw RfbException.ProtocolViolation("Encoding tidak dikenal: $encoding")
            }
        }
        listener.onUpdateEnd()
        if (config.autoRequestUpdates) requestUpdate(incremental = !resized)
    }

    private fun readRaw(x: Int, y: Int, w: Int, h: Int) {
        checkInside(x, y, w, h, "Raw")
        if (w == 0 || h == 0) return
        val rowBytes = w * PixelFormat.RGBX8888.bytesPerPixel
        val bandRows = maxOf(1, config.maxBandBytes / rowBytes)
        val needed = bandRows * rowBytes
        if (band.size < needed) band = ByteArray(needed)
        var done = 0
        while (done < h) {
            val rows = minOf(bandRows, h - done)
            input.readFully(band, 0, rows * rowBytes)
            listener.onRawRows(x, y + done, w, rows, band, 0)
            done += rows
        }
    }

    private fun readCopyRect(x: Int, y: Int, w: Int, h: Int) {
        val srcX = input.readUnsignedShort()
        val srcY = input.readUnsignedShort()
        checkInside(x, y, w, h, "CopyRect (tujuan)")
        checkInside(srcX, srcY, w, h, "CopyRect (sumber)")
        listener.onCopyRect(x, y, w, h, srcX, srcY)
    }

    /** Pseudo-encoding Cursor: (x, y) = hotspot, lalu piksel RGBX dan mask bit per baris (RFC 6143 bagian 7.8.1). */
    private fun readCursor(hotX: Int, hotY: Int, w: Int, h: Int) {
        if (w * h > MAX_CURSOR_PIXELS) throw RfbException.ProtocolViolation("Kursor terlalu besar: ${w}x$h")
        if (w == 0 || h == 0) {
            listener.onCursor(hotX, hotY, 0, 0, ByteArray(0))
            return
        }
        val rgba = ByteArray(w * h * PixelFormat.RGBX8888.bytesPerPixel)
        input.readFully(rgba)
        val maskRow = (w + 7) / 8
        val mask = ByteArray(maskRow * h)
        input.readFully(mask)
        for (row in 0 until h) {
            for (col in 0 until w) {
                val bit = (mask[row * maskRow + col / 8].toInt() ushr (7 - col % 8)) and 1
                rgba[(row * w + col) * 4 + 3] = if (bit == 1) 0xFF.toByte() else 0
            }
        }
        listener.onCursor(hotX, hotY, w, h, rgba)
    }

    private fun checkInside(x: Int, y: Int, w: Int, h: Int, what: String) {
        if (x + w > fbWidth || y + h > fbHeight) {
            throw RfbException.ProtocolViolation(
                "Persegi $what ($x,$y ${w}x$h) di luar desktop ${fbWidth}x$fbHeight",
            )
        }
    }

    private fun readServerCutText() {
        readBytes(3) // padding
        val length = input.readInt()
        if (length < 0) {
            // Panjang negatif dipakai Extended Clipboard, yang tidak diiklankan RIFT; lewati.
            skipFully(-length.toLong())
            return
        }
        val keep = minOf(length, MAX_CUT_TEXT_BYTES)
        val text = String(readBytes(keep), Charsets.ISO_8859_1)
        skipFully((length - keep).toLong())
        listener.onServerCutText(text)
    }

    // ---------------------------------------------------------------- pesan klien

    /** Meminta update framebuffer untuk area tertentu (default: seluruh desktop). */
    fun requestUpdate(
        incremental: Boolean,
        x: Int = 0,
        y: Int = 0,
        width: Int = fbWidth,
        height: Int = fbHeight,
    ) = send {
        it.writeByte(MSG_FRAMEBUFFER_UPDATE_REQUEST)
        it.writeByte(if (incremental) 1 else 0)
        it.writeShort(x)
        it.writeShort(y)
        it.writeShort(width)
        it.writeShort(height)
    }

    /** Peristiwa tombol; [keysym] adalah nilai X11 keysym. */
    fun sendKeyEvent(down: Boolean, keysym: Int) = send {
        it.writeByte(MSG_KEY_EVENT)
        it.writeByte(if (down) 1 else 0)
        it.writeShort(0)
        it.writeInt(keysym)
    }

    /** Peristiwa pointer; bit 0 = tombol kiri, 1 = tengah, 2 = kanan, 3/4 = roda. Koordinat dijepit ke desktop. */
    fun sendPointerEvent(buttonMask: Int, x: Int, y: Int) = send {
        it.writeByte(MSG_POINTER_EVENT)
        it.writeByte(buttonMask and 0xFF)
        it.writeShort(x.coerceIn(0, maxOf(0, fbWidth - 1)))
        it.writeShort(y.coerceIn(0, maxOf(0, fbHeight - 1)))
    }

    /** Mengirim teks clipboard; RFC 6143 hanya mendefinisikan ISO-8859-1 (karakter lain menjadi '?'). */
    fun sendClientCutText(text: String) {
        val bytes = text.toByteArray(Charsets.ISO_8859_1).let {
            if (it.size > MAX_CUT_TEXT_BYTES) it.copyOf(MAX_CUT_TEXT_BYTES) else it
        }
        send {
            it.writeByte(MSG_CLIENT_CUT_TEXT)
            it.write(ByteArray(3))
            it.writeInt(bytes.size)
            it.write(bytes)
        }
    }

    /** Menghentikan [runLoop] dan menutup stream dasar. Aman dipanggil berulang dan dari thread mana pun. */
    override fun close() {
        closed = true
        closeQuietly(rawInput)
        closeQuietly(rawOutput)
    }

    // ---------------------------------------------------------------- utilitas

    private inline fun <T> guardEof(block: () -> T): T =
        try {
            block()
        } catch (e: EOFException) {
            throw RfbException.ConnectionClosed(e)
        }

    private fun send(block: (DataOutputStream) -> Unit) {
        synchronized(writeLock) {
            block(output)
            output.flush()
        }
    }

    private fun readBytes(count: Int): ByteArray = ByteArray(count).also { input.readFully(it) }

    private fun readReason(): String = readText(MAX_REASON_BYTES, "alasan")

    private fun readText(maxBytes: Int, what: String): String {
        val length = input.readInt()
        if (length < 0 || length > maxBytes) {
            throw RfbException.ProtocolViolation("Panjang $what tidak wajar: $length")
        }
        return String(readBytes(length), Charsets.UTF_8)
    }

    private fun skipFully(count: Long) {
        var remaining = count
        while (remaining > 0) {
            val chunk = minOf(remaining, scratch.size.toLong()).toInt()
            input.readFully(scratch, 0, chunk)
            remaining -= chunk
        }
    }

    private fun closeQuietly(c: Closeable) {
        try {
            c.close()
        } catch (e: IOException) {
            // Stream sudah rusak atau tertutup; tidak ada yang dapat dipulihkan.
        }
    }

    companion object {
        const val SECURITY_NONE = 1
        const val SECURITY_VNC = 2

        private const val MSG_SET_PIXEL_FORMAT = 0
        private const val MSG_SET_ENCODINGS = 2
        private const val MSG_FRAMEBUFFER_UPDATE_REQUEST = 3
        private const val MSG_KEY_EVENT = 4
        private const val MSG_POINTER_EVENT = 5
        private const val MSG_CLIENT_CUT_TEXT = 6

        private const val MSG_FRAMEBUFFER_UPDATE = 0
        private const val MSG_SET_COLOUR_MAP_ENTRIES = 1
        private const val MSG_BELL = 2
        private const val MSG_SERVER_CUT_TEXT = 3

        private const val INPUT_BUFFER_BYTES = 64 * 1024
        private const val OUTPUT_BUFFER_BYTES = 16 * 1024
        private const val SCRATCH_BYTES = 4096
        private const val MAX_NAME_BYTES = 64 * 1024
        private const val MAX_REASON_BYTES = 64 * 1024
        private const val MAX_CUT_TEXT_BYTES = 1 shl 20
        private const val MAX_CURSOR_PIXELS = 1024 * 1024
    }
}
