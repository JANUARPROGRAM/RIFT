package com.rift.framebuffer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FramebufferTest {

    /** Piksel RGBX dengan warna 0xRRGGBB. */
    private fun px(vararg colors: Int): ByteArray {
        val out = ByteArray(colors.size * 4)
        colors.forEachIndexed { i, c ->
            out[i * 4] = (c shr 16).toByte()
            out[i * 4 + 1] = (c shr 8).toByte()
            out[i * 4 + 2] = c.toByte()
            out[i * 4 + 3] = 0xFF.toByte()
        }
        return out
    }

    private fun fb(w: Int, h: Int) = Framebuffer().also { it.resize(w, h) }

    @Test
    fun resize_awalHitamSeluruhnyaDirty() {
        val f = fb(8, 4)
        assertEquals(8, f.width)
        assertEquals(4, f.height)
        assertEquals(0x000000, f.rgbAt(7, 3))
        assertEquals(DirtyRect(0, 0, 8, 4), f.takeDirty())
        assertNull("dirty harus bersih setelah diambil", f.takeDirty())
    }

    @Test
    fun rawRows_penuhLebarDanSebagian() {
        val f = fb(4, 3)
        f.takeDirty()
        f.onRawRows(0, 1, 4, 1, px(1, 2, 3, 4), 0) // baris penuh
        assertEquals(DirtyRect(0, 1, 4, 2), f.takeDirty())
        assertEquals(3, f.rgbAt(2, 1))

        f.onRawRows(1, 0, 2, 2, px(0xAA0000, 0x00BB00, 0x0000CC, 0xDDDDDD), 0) // persegi 2x2 di (1,0)
        assertEquals(DirtyRect(1, 0, 3, 2), f.takeDirty())
        assertEquals(0xAA0000, f.rgbAt(1, 0))
        assertEquals(0x00BB00, f.rgbAt(2, 0))
        assertEquals(0x0000CC, f.rgbAt(1, 1))
        assertEquals(0xDDDDDD, f.rgbAt(2, 1))
        assertEquals(0, f.rgbAt(0, 0)) // di luar persegi tidak tersentuh
    }

    @Test
    fun rawRowsDenganOffset() {
        val f = fb(2, 2)
        f.onRawRows(0, 1, 2, 1, px(9, 9, 5, 6), 8) // lewati 2 piksel pertama
        assertEquals(5, f.rgbAt(0, 1))
        assertEquals(6, f.rgbAt(1, 1))
    }

    @Test
    fun fillRect_warnaLittleEndianMemori() {
        val f = fb(4, 4)
        f.takeDirty()
        // byte memori R=0x11, G=0x22, B=0x33, X=0x44 -> Int little-endian 0x44332211
        f.onFillRect(1, 1, 2, 2, 0x44332211)
        assertEquals(DirtyRect(1, 1, 3, 3), f.takeDirty())
        assertEquals(0x112233, f.rgbAt(1, 1))
        assertEquals(0x112233, f.rgbAt(2, 2))
        assertEquals(0, f.rgbAt(3, 3))
    }

    @Test
    fun copyRect_tanpaTumpangTindih() {
        val f = fb(6, 2)
        f.onRawRows(0, 0, 3, 1, px(1, 2, 3), 0)
        f.onCopyRect(3, 1, 3, 1, 0, 0)
        assertEquals(listOf(1, 2, 3), (3..5).map { f.rgbAt(it, 1) })
    }

    @Test
    fun copyRect_tumpangTindihDalamSatuBarisKeKanan() {
        val f = fb(6, 1)
        f.onRawRows(0, 0, 6, 1, px(1, 2, 3, 4, 5, 6), 0)
        f.onCopyRect(2, 0, 4, 1, 0, 0) // geser 4 piksel ke kanan sebanyak 2
        assertEquals(listOf(1, 2, 1, 2, 3, 4), (0..5).map { f.rgbAt(it, 0) })
    }

    @Test
    fun copyRect_tumpangTindihKeBawahDanKeAtas() {
        val down = fb(1, 5)
        down.onRawRows(0, 0, 1, 5, px(1, 2, 3, 4, 5), 0)
        down.onCopyRect(0, 1, 1, 4, 0, 0) // ke bawah: harus iterasi dari bawah
        assertEquals(listOf(1, 1, 2, 3, 4), (0..4).map { down.rgbAt(0, it) })

        val up = fb(1, 5)
        up.onRawRows(0, 0, 1, 5, px(1, 2, 3, 4, 5), 0)
        up.onCopyRect(0, 0, 1, 4, 0, 1) // ke atas: iterasi dari atas
        assertEquals(listOf(2, 3, 4, 5, 5), (0..4).map { up.rgbAt(0, it) })
    }

    @Test
    fun dirtyAdalahGabunganSemuaPerubahan() {
        val f = fb(20, 20)
        f.takeDirty()
        f.onFillRect(2, 3, 2, 2, 0)
        f.onFillRect(10, 12, 4, 3, 0)
        assertEquals(DirtyRect(2, 3, 14, 15), f.takeDirty())
        f.onFillRect(0, 0, 0, 0, 0) // area kosong tidak menandai dirty
        assertNull(f.takeDirty())
    }

    @Test
    fun resizeMemakaiUlangBufferDanMembersihkanIsi() {
        val f = fb(10, 10)
        f.onFillRect(0, 0, 10, 10, 0x00FFFFFF)
        val g1 = f.generation
        var firstBuffer: java.nio.ByteBuffer? = null
        f.read { b, _, _, _ -> firstBuffer = b }

        f.resize(5, 5) // lebih kecil: buffer yang sama dipakai ulang, isi dibersihkan
        var secondBuffer: java.nio.ByteBuffer? = null
        f.read { b, _, _, _ -> secondBuffer = b }
        assertTrue("buffer harus dipakai ulang", firstBuffer === secondBuffer)
        assertEquals(0, f.rgbAt(4, 4))
        assertEquals(g1 + 1, f.generation)

        f.resize(20, 20) // lebih besar: alokasi ulang
        assertEquals(20, f.width)
        assertEquals(g1 + 2, f.generation)
    }

    @Test
    fun readMemberiBufferBerisiBarisBersambung() {
        val f = fb(3, 2)
        f.onRawRows(0, 1, 3, 1, px(0x010203, 0x040506, 0x070809), 0)
        f.read { buf, w, h, _ ->
            assertEquals(3, w)
            assertEquals(2, h)
            assertEquals(0, buf.position())
            assertEquals(24, buf.limit())
            assertEquals(0x01.toByte(), buf.get(12)) // awal baris 1 = byte R piksel pertama
            assertEquals(0x09.toByte(), buf.get(12 + 8 + 2))
        }
    }

    @Test
    fun kursorDisimpanDenganVersi() {
        val f = fb(2, 2)
        assertNull(f.cursor)
        val v0 = f.cursorVersion
        f.onCursor(1, 2, 3, 4, ByteArray(48))
        val c = f.cursor!!
        assertEquals(1, c.hotX)
        assertEquals(2, c.hotY)
        assertTrue(c.isVisible)
        assertEquals(v0 + 1, f.cursorVersion)
        f.onCursor(0, 0, 0, 0, ByteArray(0))
        assertTrue(!f.cursor!!.isVisible)
    }

    @Test
    fun areaDiLuarFramebufferDitolak() {
        val f = fb(4, 4)
        try {
            f.onFillRect(3, 3, 2, 2, 0)
            fail("seharusnya IllegalStateException")
        } catch (e: IllegalStateException) {
            // diharapkan
        }
    }
}
