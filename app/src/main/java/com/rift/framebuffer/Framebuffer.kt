package com.rift.framebuffer

import com.rift.protocol.RfbListener
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Area yang berubah sejak pengambilan terakhir; [right] dan [bottom] eksklusif. */
data class DirtyRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/** Gambar kursor jarak jauh: RGBA lurus (bukan premultiplied), hotspot relatif pojok kiri atas. */
class CursorImage(val hotX: Int, val hotY: Int, val width: Int, val height: Int, val rgba: ByteArray) {
    val isVisible: Boolean get() = width > 0 && height > 0
}

/**
 * Framebuffer desktop jarak jauh dalam format RGBX8888 (byte R, G, B, X per piksel).
 *
 * Ditulis thread jaringan lewat [RfbListener]; dibaca thread render lewat [read].
 * Semua akses dilindungi satu kunci. Buffer berupa direct ByteBuffer yang dipakai ulang saat
 * ukuran desktop berubah selama kapasitasnya cukup, supaya renderer dapat mengunggah baris
 * dirty ke GPU tanpa salinan perantara dan tanpa alokasi per frame.
 */
class Framebuffer : RfbListener {

    private val lock = Any()
    private var buffer: ByteBuffer = allocate(0)
    private var cursorState: CursorImage? = null
    private var scratch = ByteArray(0)

    private var widthValue = 0
    private var heightValue = 0
    private var generationValue = 0
    private var cursorVersionValue = 0

    private var dirtyLeft = 0
    private var dirtyTop = 0
    private var dirtyRight = 0
    private var dirtyBottom = 0
    private var hasDirty = false

    val width: Int get() = synchronized(lock) { widthValue }
    val height: Int get() = synchronized(lock) { heightValue }

    /** Bertambah setiap ukuran berubah; renderer wajib membuat ulang tekstur saat nilainya berganti. */
    val generation: Int get() = synchronized(lock) { generationValue }

    /** Kursor terakhir dari server, atau null bila server belum mengirim. */
    val cursor: CursorImage? get() = synchronized(lock) { cursorState }

    /** Bertambah setiap [onCursor]; renderer cukup membandingkan versi untuk tahu gambar berubah. */
    val cursorVersion: Int get() = synchronized(lock) { cursorVersionValue }

    /** Menetapkan ukuran awal (dari ServerInit) atau baru. Isi menjadi hitam dan seluruhnya dirty. */
    fun resize(width: Int, height: Int) {
        require(width > 0 && height > 0) { "Ukuran framebuffer harus positif: ${width}x$height" }
        synchronized(lock) { resizeLocked(width, height) }
    }

    /**
     * Membaca piksel di bawah kunci. [block] menerima buffer (posisi 0, limit = ukuran data),
     * lebar, tinggi, dan generation. Buffer tidak boleh disimpan di luar [block].
     * Baris y berada pada byte `y * width * 4`, sehingga pita baris penuh bersambung di memori.
     */
    fun <T> read(block: (pixels: ByteBuffer, width: Int, height: Int, generation: Int) -> T): T =
        synchronized(lock) {
            val raw: Buffer = buffer
            raw.clear()
            raw.limit(widthValue * heightValue * BPP)
            block(buffer, widthValue, heightValue, generationValue)
        }

    /** Mengambil dan menghapus gabungan semua area yang berubah, atau null bila tidak ada. */
    fun takeDirty(): DirtyRect? = synchronized(lock) {
        if (!hasDirty) return null
        hasDirty = false
        DirtyRect(dirtyLeft, dirtyTop, dirtyRight, dirtyBottom)
    }

    /** Warna 0xRRGGBB pada (x, y); untuk tes dan diagnostik, bukan jalur render. */
    fun rgbAt(x: Int, y: Int): Int = synchronized(lock) {
        require(x in 0 until widthValue && y in 0 until heightValue) { "($x,$y) di luar framebuffer" }
        val raw: Buffer = buffer
        raw.position((y * widthValue + x) * BPP)
        val r = buffer.get().toInt() and 0xFF
        val g = buffer.get().toInt() and 0xFF
        val b = buffer.get().toInt() and 0xFF
        (r shl 16) or (g shl 8) or b
    }

    // ------------------------------------------------------------ RfbListener

    override fun onDesktopSize(width: Int, height: Int) = resize(width, height)

    override fun onRawRows(x: Int, y: Int, width: Int, rows: Int, pixels: ByteArray, offset: Int) {
        synchronized(lock) {
            checkInside(x, y, width, rows)
            val raw: Buffer = buffer
            if (x == 0 && width == widthValue) {
                raw.position(y * widthValue * BPP)
                buffer.put(pixels, offset, rows * width * BPP)
            } else {
                for (r in 0 until rows) {
                    raw.position(((y + r) * widthValue + x) * BPP)
                    buffer.put(pixels, offset + r * width * BPP, width * BPP)
                }
            }
            markDirty(x, y, width, rows)
        }
    }

    override fun onFillRect(x: Int, y: Int, width: Int, height: Int, color: Int) {
        synchronized(lock) {
            checkInside(x, y, width, height)
            val rowBytes = width * BPP
            ensureScratch(rowBytes)
            for (i in 0 until width) {
                val o = i * BPP
                scratch[o] = color.toByte()
                scratch[o + 1] = (color ushr 8).toByte()
                scratch[o + 2] = (color ushr 16).toByte()
                scratch[o + 3] = (color ushr 24).toByte()
            }
            val raw: Buffer = buffer
            for (r in 0 until height) {
                raw.position(((y + r) * widthValue + x) * BPP)
                buffer.put(scratch, 0, rowBytes)
            }
            markDirty(x, y, width, height)
        }
    }

    override fun onCopyRect(dstX: Int, dstY: Int, width: Int, height: Int, srcX: Int, srcY: Int) {
        synchronized(lock) {
            checkInside(dstX, dstY, width, height)
            checkInside(srcX, srcY, width, height)
            val rowBytes = width * BPP
            ensureScratch(rowBytes)
            val raw: Buffer = buffer
            // Tiap baris disalin lewat scratch utuh dulu, jadi tumpang tindih dalam satu baris aman;
            // urutan baris dipilih agar sumber tidak tertimpa sebelum dibaca.
            val order = if (dstY > srcY) (height - 1 downTo 0) else (0 until height)
            for (r in order) {
                raw.position(((srcY + r) * widthValue + srcX) * BPP)
                buffer.get(scratch, 0, rowBytes)
                raw.position(((dstY + r) * widthValue + dstX) * BPP)
                buffer.put(scratch, 0, rowBytes)
            }
            markDirty(dstX, dstY, width, height)
        }
    }

    override fun onCursor(hotX: Int, hotY: Int, width: Int, height: Int, rgba: ByteArray) {
        synchronized(lock) {
            cursorState = CursorImage(hotX, hotY, width, height, rgba)
            cursorVersionValue++
        }
    }

    // ------------------------------------------------------------ internal

    private fun resizeLocked(width: Int, height: Int) {
        val needed = width * height * BPP
        if (buffer.capacity() < needed) {
            buffer = allocate(needed)
        } else {
            // Pakai ulang buffer yang cukup besar; bersihkan agar isi lama tidak bocor ke desktop baru.
            val raw: Buffer = buffer
            raw.clear()
            raw.limit(needed)
            ensureScratch(ZERO_CHUNK)
            java.util.Arrays.fill(scratch, 0, ZERO_CHUNK, 0)
            var left = needed
            while (left > 0) {
                val n = minOf(left, ZERO_CHUNK)
                buffer.put(scratch, 0, n)
                left -= n
            }
        }
        widthValue = width
        heightValue = height
        generationValue++
        hasDirty = false
        markDirty(0, 0, width, height)
    }

    private fun checkInside(x: Int, y: Int, w: Int, h: Int) {
        check(x >= 0 && y >= 0 && w >= 0 && h >= 0 && x + w <= widthValue && y + h <= heightValue) {
            "Area ($x,$y ${w}x$h) di luar framebuffer ${widthValue}x$heightValue; lupa resize() setelah handshake?"
        }
    }

    private fun markDirty(x: Int, y: Int, w: Int, h: Int) {
        if (w == 0 || h == 0) return
        if (!hasDirty) {
            dirtyLeft = x; dirtyTop = y; dirtyRight = x + w; dirtyBottom = y + h
            hasDirty = true
        } else {
            if (x < dirtyLeft) dirtyLeft = x
            if (y < dirtyTop) dirtyTop = y
            if (x + w > dirtyRight) dirtyRight = x + w
            if (y + h > dirtyBottom) dirtyBottom = y + h
        }
    }

    private fun ensureScratch(size: Int) {
        if (scratch.size < size) scratch = ByteArray(size)
    }

    private companion object {
        const val BPP = 4
        const val ZERO_CHUNK = 64 * 1024

        // Direct buffer little-endian; referensi bertipe Buffer dipakai untuk position/limit/clear
        // agar tidak memanggil override kovarian JDK 9+ yang tidak ada di Android lama.
        fun allocate(size: Int): ByteBuffer = ByteBuffer.allocateDirect(size).order(ByteOrder.LITTLE_ENDIAN)
    }
}
