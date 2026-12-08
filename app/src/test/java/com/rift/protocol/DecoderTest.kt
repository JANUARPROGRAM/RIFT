package com.rift.protocol

import com.rift.framebuffer.Framebuffer
import com.rift.jvmtesting.bytes
import com.rift.jvmtesting.bytesOf
import com.rift.jvmtesting.runRfbSession
import com.rift.jvmtesting.runUntilServerCloses
import com.rift.jvmtesting.writeRectHeader
import com.rift.jvmtesting.writeUpdate
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.Random
import java.util.zip.Deflater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Tes dekoder terhadap data yang dikodekan oleh encoder uji yang ditulis terpisah dari dekoder
 * (mengikuti RFC 6143). Kebenaran terhadap server nyata diperiksa XvncIntegrationTest.
 */
class DecoderTest {

    private class Img(val w: Int, val h: Int) {
        val rgb = IntArray(w * h)
        operator fun get(x: Int, y: Int) = rgb[y * w + x]
        operator fun set(x: Int, y: Int, v: Int) { rgb[y * w + x] = v }
    }

    /** Framebuffer sebagai listener, dengan potret hasil setiap akhir update. */
    private class Tee(val fb: Framebuffer, val onEnd: (Int) -> Unit = {}) : RfbListener by fb {
        var updates = 0
        override fun onUpdateEnd() { fb.onUpdateEnd(); onEnd(++updates) }
    }

    private fun Framebuffer.assertImage(img: Img, x0: Int, y0: Int, what: String) {
        for (y in 0 until img.h) for (x in 0 until img.w) {
            val actual = rgbAt(x0 + x, y0 + y)
            if (actual != img[x, y]) {
                fail("$what: piksel ($x,$y) = %06x, diharapkan %06x".format(actual, img[x, y]))
            }
        }
    }

    private fun DataOutputStream.rgbx(rgb: Int) {
        writeByte(rgb shr 16); writeByte(rgb shr 8); writeByte(rgb); writeByte(0)
    }

    private fun DataOutputStream.cpixel(rgb: Int) {
        writeByte(rgb shr 16); writeByte(rgb shr 8); writeByte(rgb)
    }

    private fun session(config: RfbConfig = RfbConfig(autoRequestUpdates = false), listener: RfbListener, script: (DataOutputStream) -> Unit) =
        runRfbSession(config, listener, serverScript = script, clientBlock = { client, info ->
            (listener as? Tee)?.fb?.resize(info.width, info.height) ?: (listener as? Framebuffer)?.resize(info.width, info.height)
            client.runUntilServerCloses()
        })

    // ------------------------------------------------------------ Hextile

    @Test(timeout = 15_000)
    fun hextile_semuaJenisUbinDanWarnaBertahan() {
        val a = 0x112233; val b = 0x445566; val c = 0x778899; val d = 0xAABBCC; val e = 0xDDEEFF
        val rnd = Random(7)
        val rawTile20 = IntArray(8 * 16) { rnd.nextInt(0x1000000) } // ubin (2,0): 8x16
        val rawTile21 = IntArray(8 * 4) { rnd.nextInt(0x1000000) } // ubin (2,1): 8x4

        // Gambar harapan 40x20, dibangun dari definisi ubin (bukan dari kode dekoder).
        val exp = Img(40, 20)
        fun rect(x: Int, y: Int, w: Int, h: Int, v: Int) { for (yy in y until y + h) for (xx in x until x + w) exp[xx, yy] = v }
        rect(0, 0, 16, 16, a)                       // ubin (0,0): latar A
        rect(16, 0, 16, 16, b)                      // ubin (1,0): latar B ...
        rect(16 + 2, 3, 4, 2, c)                    //   ... subrect depan C
        rect(16 + 10, 10, 6, 6, c)
        for (i in rawTile20.indices) exp[32 + i % 8, i / 8] = rawTile20[i] // ubin (2,0) mentah
        rect(0, 16, 16, 4, b)                       // ubin (0,1): latar B bertahan (A tidak)
        rect(0, 16, 2, 1, d)                        //   subrect berwarna D
        rect(14, 16 + 2, 2, 2, e)                   //   subrect berwarna E
        rect(16, 16, 16, 4, b)                      // ubin (1,1): sub=0 -> latar B bertahan
        for (i in rawTile21.indices) exp[32 + i % 8, 16 + i / 8] = rawTile21[i]

        val rect = bytes {
            writeByte(2); rgbx(a)                                   // (0,0) BG saja
            writeByte(2 or 4 or 8); rgbx(b); rgbx(c); writeByte(2) // (1,0) BG+FG+subrect x2
            writeByte(0x23); writeByte(0x31); writeByte(0xAA); writeByte(0x55)
            writeByte(1); rawTile20.forEach { rgbx(it) }            // (2,0) mentah
            writeByte(8 or 16); writeByte(2)                        // (0,1) subrect berwarna x2
            rgbx(d); writeByte(0x00); writeByte(0x10)
            rgbx(e); writeByte(0xE2); writeByte(0x11)
            writeByte(0)                                            // (1,1) tanpa flag
            writeByte(1); rawTile21.forEach { rgbx(it) }            // (2,1) mentah
        }

        val fb = Framebuffer()
        session(listener = fb) { o ->
            o.writeUpdate(1, bytes { writeRectHeader(5, 7, 40, 20, RfbEncoding.HEXTILE); write(rect) })
        }
        fb.assertImage(exp, 5, 7, "Hextile")
        assertEquals("di luar persegi harus tetap hitam", 0, fb.rgbAt(4, 7))
        assertEquals(0, fb.rgbAt(45, 27))
    }

    @Test(timeout = 15_000)
    fun hextile_subrectDiLuarUbinDitolak() {
        val fb = Framebuffer()
        try {
            session(listener = fb) { o ->
                o.writeUpdate(1, bytes {
                    writeRectHeader(0, 0, 8, 8, RfbEncoding.HEXTILE)
                    writeByte(2 or 8); rgbx(1); writeByte(1); writeByte(0x60); writeByte(0x30) // x=6,w=4 > 8
                })
            }
            fail("seharusnya ProtocolViolation")
        } catch (e: AssertionError) {
            throw e
        } catch (e: RfbException.ProtocolViolation) {
            // diharapkan
        }
    }

    // ------------------------------------------------------------ ZRLE

    private enum class Mode { SOLID, RAW, PACKED, PLAIN_RLE, PALETTE_RLE }

    /** Encoder ZRLE uji dengan satu aliran zlib yang berlanjut antar persegi, seperti server nyata. */
    private class ZrleTestEncoder {
        private val deflater = Deflater()

        fun encodeRect(img: Img, modes: List<Mode>): ByteArray {
            val data = ByteArrayOutputStream()
            val out = DataOutputStream(data)
            var tileIndex = 0
            for (ty in 0 until img.h step 64) for (tx in 0 until img.w step 64) {
                val tw = minOf(64, img.w - tx)
                val th = minOf(64, img.h - ty)
                val px = IntArray(tw * th) { img[tx + it % tw, ty + it / tw] }
                encodeTile(out, px, tw, th, modes[tileIndex++])
            }
            return compress(data.toByteArray())
        }

        fun compress(data: ByteArray): ByteArray {
            deflater.setInput(data)
            val result = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (true) {
                val n = deflater.deflate(buf, 0, buf.size, Deflater.SYNC_FLUSH)
                result.write(buf, 0, n)
                if (n < buf.size) break
            }
            return bytes { writeInt(result.size()); write(result.toByteArray()) }
        }

        private fun DataOutputStream.cp(rgb: Int) { writeByte(rgb shr 16); writeByte(rgb shr 8); writeByte(rgb) }

        private fun DataOutputStream.runLength(len: Int) {
            var r = len - 1
            while (r >= 255) { writeByte(255); r -= 255 }
            writeByte(r)
        }

        private fun runs(px: IntArray): List<Pair<Int, Int>> {
            val out = mutableListOf<Pair<Int, Int>>()
            for (v in px) if (out.isNotEmpty() && out.last().first == v) out[out.lastIndex] = v to out.last().second + 1 else out += v to 1
            return out
        }

        private fun encodeTile(out: DataOutputStream, px: IntArray, tw: Int, th: Int, mode: Mode) {
            val colors = px.distinct()
            when (mode) {
                Mode.SOLID -> { check(colors.size == 1); out.writeByte(1); out.cp(colors[0]) }
                Mode.RAW -> { out.writeByte(0); px.forEach { out.cp(it) } }
                Mode.PACKED -> {
                    check(colors.size in 2..16)
                    out.writeByte(colors.size); colors.forEach { out.cp(it) }
                    val bits = if (colors.size == 2) 1 else if (colors.size <= 4) 2 else 4
                    for (row in 0 until th) {
                        var acc = 0; var n = 0
                        for (col in 0 until tw) {
                            acc = (acc shl bits) or colors.indexOf(px[row * tw + col]); n += bits
                            if (n == 8) { out.writeByte(acc); acc = 0; n = 0 }
                        }
                        if (n > 0) out.writeByte(acc shl (8 - n)) // baris diratakan ke batas byte
                    }
                }
                Mode.PLAIN_RLE -> {
                    out.writeByte(128)
                    for ((v, len) in runs(px)) { out.cp(v); out.runLength(len) }
                }
                Mode.PALETTE_RLE -> {
                    check(colors.size in 2..127)
                    out.writeByte(128 + colors.size); colors.forEach { out.cp(it) }
                    for ((v, len) in runs(px)) {
                        if (len == 1) out.writeByte(colors.indexOf(v)) else { out.writeByte(colors.indexOf(v) or 0x80); out.runLength(len) }
                    }
                }
            }
        }
    }

    /** Gambar 150x100: 6 ubin 64x64 (tepi 22 lebar dan 36 tinggi) dengan karakter warna berbeda. */
    private fun zrleImage(flip: Int): Img {
        val img = Img(150, 100)
        val rnd = Random(42L + flip)
        val palette5 = intArrayOf(0x010203, 0x405060, 0x708090, 0xA0B0C0, 0xF0E0D0)
        val palette16 = IntArray(16) { it * 0x101010 + 0x0A0B0C }
        for (y in 0 until 100) for (x in 0 until 150) {
            val tx = x / 64; val ty = y / 64; val lx = x % 64; val ly = y % 64
            img[x, y] = (when (ty * 3 + tx) {
                0 -> 0x336699
                1 -> if (lx < 32) 0xAA0000 else 0x00AA00
                2 -> when (lx / 8) { 0 -> 0x101010; 1 -> 0x202020; else -> 0x303030 }
                3 -> palette5[(lx / 4 + ly / 3) % 5]
                4 -> palette16[(lx + ly) % 16]
                else -> rnd.nextInt(0x1000000)
            }) xor flip
        }
        return img
    }

    @Test(timeout = 15_000)
    fun zrle_semuaSubEncoding_danAliranZlibBerlanjutAntarUpdate() {
        val encoder = ZrleTestEncoder()
        val first = zrleImage(0)
        val second = zrleImage(0x00FFFF)
        val rect1 = encoder.encodeRect(first, listOf(Mode.SOLID, Mode.PALETTE_RLE, Mode.PACKED, Mode.PLAIN_RLE, Mode.PACKED, Mode.RAW))
        val rect2 = encoder.encodeRect(second, listOf(Mode.RAW, Mode.PLAIN_RLE, Mode.PALETTE_RLE, Mode.PACKED, Mode.PALETTE_RLE, Mode.PLAIN_RLE))

        val fb = Framebuffer()
        var afterFirst: IntArray? = null
        val tee = Tee(fb) { n ->
            if (n == 1) afterFirst = IntArray(150 * 100) { fb.rgbAt(10 + it % 150, 20 + it / 150) }
        }
        session(listener = tee) { o ->
            o.writeUpdate(1, bytes { writeRectHeader(10, 20, 150, 100, RfbEncoding.ZRLE); write(rect1) })
            o.writeUpdate(1, bytes { writeRectHeader(10, 20, 150, 100, RfbEncoding.ZRLE); write(rect2) })
        }
        assertEquals(2, tee.updates)
        assertTrue("update pertama harus sama dengan gambar pertama", afterFirst!!.contentEquals(first.rgb))
        fb.assertImage(second, 10, 20, "ZRLE update kedua")
    }

    @Test(timeout = 15_000)
    fun zrle_paletRleDenganBanyakWarna_sampai127() {
        // Regresi: server nyata memakai palet RLE hingga 127 warna (ditemukan lewat uji Xvnc).
        for (colorCount in listOf(17, 100, 127)) {
            val img = Img(64, 64)
            for (y in 0 until 64) for (x in 0 until 64) img[x, y] = (((x / 2 + y * 3) % colorCount) * 0x010203 + 0x0A0B0C) and 0xFFFFFF
            val encoder = ZrleTestEncoder()
            val rect = encoder.encodeRect(img, listOf(Mode.PALETTE_RLE))
            val fb = Framebuffer()
            session(listener = fb) { o ->
                o.writeUpdate(1, bytes { writeRectHeader(3, 4, 64, 64, RfbEncoding.ZRLE); write(rect) })
            }
            fb.assertImage(img, 3, 4, "ZRLE palet RLE $colorCount warna")
        }
    }

    private fun assertZrleViolation(payload: (ZrleTestEncoder) -> ByteArray) {
        val fb = Framebuffer()
        val encoder = ZrleTestEncoder()
        try {
            session(listener = fb) { o ->
                o.writeUpdate(1, bytes { writeRectHeader(0, 0, 8, 8, RfbEncoding.ZRLE); write(payload(encoder)) })
            }
            fail("seharusnya ProtocolViolation")
        } catch (e: RfbException.ProtocolViolation) {
            // diharapkan
        }
    }

    @Test(timeout = 15_000)
    fun zrle_subEncodingTidakValidDitolak() {
        assertZrleViolation { it.compress(bytesOf(17)) }
        assertZrleViolation { it.compress(bytesOf(129)) }
        assertZrleViolation { it.compress(bytesOf(77)) }
    }

    @Test(timeout = 15_000)
    fun zrle_indeksPaletDiLuarRentangDitolak() {
        // palet 3 warna (sub=3, 2 bit per indeks) tetapi indeks 3 muncul
        assertZrleViolation { it.compress(bytes { write(bytesOf(3, 1, 1, 1, 2, 2, 2, 3, 3, 3)); write(ByteArray(8) { 0xFF.toByte() }) }) }
    }

    @Test(timeout = 15_000)
    fun zrle_runMelewatiBatasUbinDitolak() {
        // RLE polos: satu run 70 piksel pada ubin 8x8 = 64 piksel
        assertZrleViolation { it.compress(bytesOf(128, 1, 2, 3, 69)) }
    }

    @Test(timeout = 15_000)
    fun zrle_aliranZlibRusakDitolak() {
        assertZrleViolation { bytes { writeInt(16); write(ByteArray(16) { (it * 37 + 11).toByte() }) } }
    }

    @Test(timeout = 15_000)
    fun zrle_dataTerpotongDitolak() {
        // ubin mentah 8x8 butuh 192 byte, hanya 9 yang ada
        assertZrleViolation { it.compress(bytes { writeByte(0); write(ByteArray(8)) }) }
    }

    // ------------------------------------------------------------ kursor dan negosiasi

    @Test(timeout = 15_000)
    fun kursor_alfaDariMaskBit() {
        val fb = Framebuffer()
        session(listener = fb) { o ->
            o.writeUpdate(1, bytes {
                writeRectHeader(1, 2, 3, 2, RfbEncoding.CURSOR) // hotspot (1,2), 3x2
                for (i in 0 until 6) { writeByte(10 + i); writeByte(20 + i); writeByte(30 + i); writeByte(0) }
                writeByte(0b101_00000); writeByte(0b010_00000) // mask 1 byte per baris
            })
            o.writeUpdate(1, bytes { writeRectHeader(0, 0, 0, 0, RfbEncoding.CURSOR) }) // sembunyikan
        }
        val c = fb.cursor!!
        assertTrue("kursor kedua menyembunyikan", !c.isVisible)
        assertEquals(2, fb.cursorVersion)
    }

    @Test(timeout = 15_000)
    fun kursor_isiPikselDanAlfa() {
        val seen = mutableListOf<ByteArray>()
        val listener = object : RfbListener {
            override fun onCursor(hotX: Int, hotY: Int, width: Int, height: Int, rgba: ByteArray) {
                assertEquals(1, hotX); assertEquals(2, hotY); assertEquals(3, width); assertEquals(2, height)
                seen += rgba
            }
        }
        runRfbSession(listener = listener, serverScript = { o ->
            o.writeUpdate(1, bytes {
                writeRectHeader(1, 2, 3, 2, RfbEncoding.CURSOR)
                for (i in 0 until 6) { writeByte(10 + i); writeByte(20 + i); writeByte(30 + i); writeByte(0) }
                writeByte(0b101_00000); writeByte(0b010_00000)
            })
        }, clientBlock = { client, _ -> client.runUntilServerCloses() })
        val rgba = seen.single()
        assertEquals(24, rgba.size)
        // piksel (0,0): RGB 10,20,30 dengan mask bit 1 -> alfa 255; piksel (1,0): mask 0 -> alfa 0
        assertEquals(listOf(10, 20, 30, 255), (0..3).map { rgba[it].toInt() and 0xFF })
        assertEquals(listOf(11, 21, 31, 0), (4..7).map { rgba[it].toInt() and 0xFF })
        assertEquals(255, rgba[11].toInt() and 0xFF) // (2,0): bit ketiga = 1
        assertEquals(0, rgba[12 + 3].toInt() and 0xFF) // (0,1): mask baris 2 = 010 -> bit pertama 0
        assertEquals(255, rgba[16 + 3].toInt() and 0xFF) // (1,1)
        assertEquals(0, rgba[20 + 3].toInt() and 0xFF) // (2,1)
    }

    @Test(timeout = 15_000)
    fun encodingYangTidakDiiklankanDitolak_danSetEncodingsMengikutiConfig() {
        val config = RfbConfig(autoRequestUpdates = false, encodings = listOf(RfbEncoding.RAW, RfbEncoding.DESKTOP_SIZE))
        var caught: RfbException.ProtocolViolation? = null
        runRfbSession(config, object : RfbListener {}, serverScript = { o ->
            o.writeUpdate(1, bytes { writeRectHeader(0, 0, 8, 8, RfbEncoding.ZRLE); writeInt(0) })
        }, clientBlock = { client, _ ->
            try { client.runLoop() } catch (e: RfbException.ProtocolViolation) { caught = e }
        })
        assertNotNull("ZRLE tidak diiklankan, jadi server tidak boleh mengirimnya", caught)
        assertTrue("penyebab harus encoding yang tidak dinegosiasikan: ${caught?.message}",
            caught!!.message!!.contains("tidak dinegosiasikan"))
    }

    @Test
    fun configMenolakDaftarEncodingTidakValid() {
        for (bad in listOf(
            listOf(RfbEncoding.ZRLE, RfbEncoding.DESKTOP_SIZE), // tanpa Raw
            listOf(RfbEncoding.RAW, RfbEncoding.ZRLE), // tanpa DesktopSize
            listOf(RfbEncoding.RAW, RfbEncoding.RAW, RfbEncoding.DESKTOP_SIZE),
            listOf(RfbEncoding.RAW, RfbEncoding.DESKTOP_SIZE, 7), // Tight tidak didukung
        )) {
            try {
                RfbConfig(encodings = bad)
                fail("seharusnya IllegalArgumentException untuk $bad")
            } catch (e: IllegalArgumentException) {
                // diharapkan
            }
        }
    }
}
