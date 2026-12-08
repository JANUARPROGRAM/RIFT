package com.rift.protocol

import com.rift.framebuffer.Framebuffer
import com.rift.network.TcpConnector
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Tes integrasi terhadap server VNC nyata (TigerVNC Xvnc). Dilewati kecuali variabel lingkungan
 * diatur; lihat tools/xvnc-integration.sh yang menyiapkan server dan menjalankan tes ini.
 *
 *  RIFT_VNC_PORT      port server (wajib agar tes berjalan)
 *  RIFT_VNC_PASSWORD  password VNC server
 *  RIFT_VNC_WIDTH / RIFT_VNC_HEIGHT  geometri server
 *  RIFT_VNC_RGB       warna latar root dalam hex RRGGBB (diatur server via xsetroot)
 */
class XvncIntegrationTest {

    private val port = System.getenv("RIFT_VNC_PORT")?.toIntOrNull()
    private val password = System.getenv("RIFT_VNC_PASSWORD") ?: ""
    private val width = System.getenv("RIFT_VNC_WIDTH")?.toIntOrNull() ?: 640
    private val height = System.getenv("RIFT_VNC_HEIGHT")?.toIntOrNull() ?: 480
    private val rgb = System.getenv("RIFT_VNC_RGB") ?: "ff0000"

    /** Framebuffer sederhana sisi klien yang membuktikan seluruh desktop terisi dengan format RGBX. */
    private class Canvas(var w: Int, var h: Int) : RfbListener {
        var pixels = ByteArray(w * h * 4)
        var covered = BooleanArray(w * h)
        val updates = CountDownLatch(1)
        override fun onDesktopSize(width: Int, height: Int) {
            w = width; h = height; pixels = ByteArray(w * h * 4); covered = BooleanArray(w * h)
        }
        override fun onRawRows(x: Int, y: Int, width: Int, rows: Int, pixels: ByteArray, offset: Int) {
            for (r in 0 until rows) {
                System.arraycopy(pixels, offset + r * width * 4, this.pixels, ((y + r) * w + x) * 4, width * 4)
                for (c in 0 until width) covered[(y + r) * w + x + c] = true
            }
        }
        override fun onFillRect(x: Int, y: Int, width: Int, height: Int, color: Int) {
            val row = ByteArray(width * 4)
            for (c in 0 until width) {
                row[c * 4] = color.toByte(); row[c * 4 + 1] = (color shr 8).toByte()
                row[c * 4 + 2] = (color shr 16).toByte(); row[c * 4 + 3] = (color shr 24).toByte()
            }
            onRawRows(x, y, width, 1, row, 0)
            for (r in 1 until height) onRawRows(x, y + r, width, 1, row, 0)
        }
        override fun onCopyRect(dstX: Int, dstY: Int, width: Int, height: Int, srcX: Int, srcY: Int) {
            val tmp = ByteArray(width * height * 4)
            for (r in 0 until height) System.arraycopy(pixels, ((srcY + r) * w + srcX) * 4, tmp, r * width * 4, width * 4)
            for (r in 0 until height) System.arraycopy(tmp, r * width * 4, pixels, ((dstY + r) * w + dstX) * 4, width * 4)
        }
        override fun onUpdateEnd() {
            if (covered.all { it }) updates.countDown()
        }
        fun pixel(x: Int, y: Int): Int {
            val i = (y * w + x) * 4
            return ((pixels[i].toInt() and 0xFF) shl 16) or ((pixels[i + 1].toInt() and 0xFF) shl 8) or (pixels[i + 2].toInt() and 0xFF)
        }
    }

    private fun open(config: RfbConfig, listener: RfbListener): RfbClient {
        val socket = TcpConnector.connect("127.0.0.1", checkNotNull(port), 3_000)
        socket.soTimeout = 5_000
        val client = RfbClient(socket.getInputStream(), socket.getOutputStream(), config, listener)
        return client
    }

    @Test(timeout = 30_000)
    fun handshakeAutentikasiDanFramebufferPenuhDariServerNyata() {
        assumeTrue("RIFT_VNC_PORT tidak diatur; tes integrasi dilewati", port != null)
        val canvas = Canvas(width, height)
        val client = open(RfbConfig(password = password), canvas)
        val info = client.handshake()
        assertEquals(width, info.width)
        assertEquals(height, info.height)
        assertFalse("server uji memakai VNC Auth", info.isUnauthenticated)
        println("Server nyata: ${info.name}, RFB ${info.protocol.major}.${info.protocol.minor}, native=${info.nativePixelFormat}")

        val failure = AtomicReference<Throwable>()
        val loop = Thread { try { client.runLoop() } catch (t: Throwable) { failure.set(t) } }
        loop.start()
        try {
            assertTrue("update penuh tidak tiba dalam 10 detik", canvas.updates.await(10, TimeUnit.SECONDS))
            val expected = rgb.toInt(16)
            // Sudut kiri atas, jauh dari kursor di tengah: warna root harus identik per kanal RGB.
            assertEquals("urutan byte RGBX salah", expected, canvas.pixel(3, 3))
            assertEquals(expected, canvas.pixel(width - 4, height - 4))

            // Pesan input diterima server tanpa memutus sesi.
            client.sendPointerEvent(0, width / 2, height / 2)
            client.sendPointerEvent(1, width / 2, height / 2)
            client.sendPointerEvent(0, width / 2, height / 2)
            client.sendKeyEvent(true, 'a'.code)
            client.sendKeyEvent(false, 'a'.code)
            client.sendClientCutText("RIFT uji clipboard")
            Thread.sleep(500)
            assertTrue("sesi harus tetap hidup setelah input", loop.isAlive)
        } finally {
            client.close()
            loop.join(5_000)
        }
        assertFalse("runLoop berakhir dengan kesalahan: ${failure.get()}", failure.get() != null)
    }

    @Test(timeout = 30_000)
    fun passwordSalahDitolakServerNyata() {
        assumeTrue("RIFT_VNC_PORT tidak diatur; tes integrasi dilewati", port != null)
        // Delapan karakter pertama harus berbeda: VNC Auth mengabaikan sisanya.
        val client = open(RfbConfig(password = "salah-$password"), object : RfbListener {})
        try {
            client.handshake()
            fail("handshake seharusnya ditolak")
        } catch (e: RfbException.AuthenticationFailed) {
            println("Alasan dari server nyata: ${e.reason}")
        } finally {
            client.close()
        }
    }

    @Test(timeout = 30_000)
    fun karakterSetelahDelapanDiabaikanServerNyata() {
        assumeTrue("RIFT_VNC_PORT tidak diatur; tes integrasi dilewati", port != null)
        // Membuktikan pemotongan 8 karakter klien identik dengan perilaku TigerVNC.
        val client = open(RfbConfig(password = password.take(8) + "-sisa-diabaikan"), object : RfbListener {})
        try {
            client.handshake()
        } finally {
            client.close()
        }
    }

    @Test(timeout = 30_000)
    fun tanpaPasswordTidakBolehMasukServerBerpassword() {
        assumeTrue("RIFT_VNC_PORT tidak diatur; tes integrasi dilewati", port != null)
        val client = open(RfbConfig(password = null), object : RfbListener {})
        try {
            client.handshake()
            fail("seharusnya AuthenticationRequired")
        } catch (e: RfbException.AuthenticationRequired) {
            // diharapkan
        } finally {
            client.close()
        }
    }

    // ------------------------------------------------------------ decoder vs server nyata

    private val rich = System.getenv("RIFT_VNC_RICH") != null

    /** Meneruskan ke Framebuffer sambil menghitung cakupan agar tahu kapan seluruh layar sudah diterima. */
    private class Capture(val fb: Framebuffer, w: Int, h: Int) : RfbListener by fb {
        private val covered = BooleanArray(w * h)
        private val width = w
        val full = CountDownLatch(1)
        private fun cover(x: Int, y: Int, w: Int, h: Int) {
            for (r in y until y + h) for (c in x until x + w) covered[r * width + c] = true
        }
        override fun onRawRows(x: Int, y: Int, width: Int, rows: Int, pixels: ByteArray, offset: Int) {
            fb.onRawRows(x, y, width, rows, pixels, offset); cover(x, y, width, rows)
        }
        override fun onFillRect(x: Int, y: Int, width: Int, height: Int, color: Int) {
            fb.onFillRect(x, y, width, height, color); cover(x, y, width, height)
        }
        override fun onCopyRect(dstX: Int, dstY: Int, width: Int, height: Int, srcX: Int, srcY: Int) {
            fb.onCopyRect(dstX, dstY, width, height, srcX, srcY); cover(dstX, dstY, width, height)
        }
        override fun onUpdateEnd() { if (covered.all { it }) full.countDown() }
    }

    private class Session(val client: RfbClient, val capture: Capture, val loop: Thread, val failure: AtomicReference<Throwable>) {
        fun close() { client.close(); loop.join(5_000) }
    }

    private fun startSession(encodings: List<Int>): Session {
        val fb = Framebuffer()
        val capture = Capture(fb, width, height)
        val client = open(RfbConfig(password = password, encodings = encodings), capture)
        val info = client.handshake()
        fb.resize(info.width, info.height)
        val failure = AtomicReference<Throwable>()
        val loop = Thread { try { client.runLoop() } catch (t: Throwable) { failure.set(t) } }
        loop.start()
        val arrived = capture.full.await(10, TimeUnit.SECONDS)
        assertTrue("layar penuh tidak tiba untuk $encodings; kesalahan loop: ${failure.get()}", arrived)
        return Session(client, capture, loop, failure)
    }

    /** Potret RGB seluruh framebuffer (byte X diabaikan). */
    private fun Framebuffer.snapshot(): IntArray = read { buf, w, h, _ ->
        IntArray(w * h) { i ->
            val o = i * 4
            ((buf.get(o).toInt() and 0xFF) shl 16) or ((buf.get(o + 1).toInt() and 0xFF) shl 8) or (buf.get(o + 2).toInt() and 0xFF)
        }
    }

    private val noCompression = listOf(RfbEncoding.RAW, RfbEncoding.CURSOR, RfbEncoding.DESKTOP_SIZE)

    private fun describeDiff(a: IntArray, b: IntArray): String {
        val first = a.indices.firstOrNull { a[it] != b[it] } ?: return "sama"
        val n = a.indices.count { a[it] != b[it] }
        return "$n piksel beda; pertama di (${first % width},${first / width}): %06x vs %06x".format(a[first], b[first])
    }

    @Test(timeout = 60_000)
    fun semuaEncodingMenghasilkanFramebufferIdentikDenganRaw() {
        assumeTrue("RIFT_VNC_PORT tidak diatur; tes integrasi dilewati", port != null)
        val variants = mapOf(
            "Hextile" to listOf(RfbEncoding.HEXTILE, RfbEncoding.RAW, RfbEncoding.CURSOR, RfbEncoding.DESKTOP_SIZE),
            "ZRLE" to listOf(RfbEncoding.ZRLE, RfbEncoding.RAW, RfbEncoding.CURSOR, RfbEncoding.DESKTOP_SIZE),
            "default (CopyRect+ZRLE+Hextile+Raw)" to RfbEncoding.DEFAULT,
        )
        val reference = startSession(noCompression).let { s -> s.capture.fb.snapshot().also { s.close() } }
        println("Referensi Raw: ${reference.distinct().size} warna berbeda")
        if (rich) {
            assertTrue("konten uji harus kaya warna (derau + gradien)", reference.distinct().size > 1_000)
            assertEquals("area solid harus tepat 0x336699", 0x336699, reference[50 * width + 50])
        }
        for ((name, encodings) in variants) {
            val s = startSession(encodings)
            val frame = s.capture.fb.snapshot()
            s.close()
            assertTrue("$name: ${describeDiff(reference, frame)}", reference.contentEquals(frame))
            assertEquals("$name: loop berakhir dengan kesalahan: ${s.failure.get()}", null, s.failure.get())
            println("$name: identik dengan Raw")
        }
    }

    @Test(timeout = 90_000)
    fun updateInkremental_termasukCopyRect_tetapIdentikDenganRaw() {
        assumeTrue("RIFT_VNC_PORT tidak diatur; tes integrasi dilewati", port != null)
        val drawCmd = System.getenv("RIFT_VNC_DRAW_CMD")
        assumeTrue("RIFT_VNC_DRAW_CMD tidak diatur (butuh python-xlib)", drawCmd != null)

        // Tiga klien terhubung sebelum layar berubah; masing-masing menerima update inkremental.
        val sessions = linkedMapOf(
            "Raw" to startSession(noCompression),
            "Hextile" to startSession(listOf(RfbEncoding.HEXTILE, RfbEncoding.COPY_RECT, RfbEncoding.RAW, RfbEncoding.CURSOR, RfbEncoding.DESKTOP_SIZE)),
            "ZRLE+CopyRect" to startSession(RfbEncoding.DEFAULT),
        )
        val before = sessions.getValue("Raw").capture.fb.snapshot()
        val exit = ProcessBuilder("sh", "-c", drawCmd).inheritIO().start().waitFor()
        assertEquals("perintah gambar gagal", 0, exit)

        // Tunggu sampai ketiganya konvergen ke keadaan yang sama (update inkremental otomatis berjalan).
        val deadline = System.currentTimeMillis() + 15_000
        var snaps: Map<String, IntArray>
        do {
            Thread.sleep(300)
            snaps = sessions.mapValues { it.value.capture.fb.snapshot() }
            val raw = snaps.getValue("Raw")
            val converged = !raw.contentEquals(before) && snaps.values.all { it.contentEquals(raw) }
        } while (!converged && System.currentTimeMillis() < deadline)

        val raw = snaps.getValue("Raw")
        sessions.values.forEach { it.close() }
        assertTrue("layar harus berubah setelah perintah gambar", !raw.contentEquals(before))
        for ((name, frame) in snaps) assertTrue("$name setelah update inkremental: ${describeDiff(raw, frame)}", raw.contentEquals(frame))
        // Hasil copy_area: area solid 0x336699 muncul di (500,420).
        assertEquals("copy_area harus menaruh warna solid di (500,420)", 0x336699, raw[430 * width + 520])
        sessions.values.forEach { assertEquals(null, it.failure.get()) }
        println("Update inkremental: Raw, Hextile, ZRLE+CopyRect identik")
    }
}
