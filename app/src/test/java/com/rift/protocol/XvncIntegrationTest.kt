package com.rift.protocol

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
}
