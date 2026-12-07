package com.rift.protocol

import com.rift.jvmtesting.hex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.fail
import org.junit.Test

/**
 * Vektor jawaban dihitung dengan pustaka DES independen (PyCryptodome) memakai aturan VNC:
 * kunci = password 8 byte dengan bit tiap byte dibalik, DES-ECB atas tantangan 16 byte.
 * Kebenaran terhadap server nyata diperiksa oleh tes integrasi Xvnc.
 */
class VncAuthTest {

    private val challenge = ByteArray(16) { it.toByte() }

    @Test
    fun passwordDelapanKarakterPertamaSaja() {
        assertEquals("1b295f9e55e78a9fda2b8b47bef764df", VncAuth.response(challenge, "Passw0rd!").hex())
        assertArrayEquals(VncAuth.response(challenge, "Passw0rd"), VncAuth.response(challenge, "Passw0rd!"))
    }

    @Test
    fun passwordPendekDiisiNol() {
        assertEquals("9c22b4f2088c3465a1562c4b9d6edb04", VncAuth.response(challenge, "abc").hex())
    }

    @Test
    fun passwordKosong() {
        assertEquals("491e890de9ace932838a49792f2213f3", VncAuth.response(challenge, "").hex())
    }

    @Test
    fun urutanBitDibalikPerByte() {
        assertEquals(0x80.toByte(), VncAuth.reverseBits(0x01))
        assertEquals(0x01.toByte(), VncAuth.reverseBits(0x80.toByte()))
        assertEquals(0xA0.toByte(), VncAuth.reverseBits(0x05))
        assertEquals(0x00.toByte(), VncAuth.reverseBits(0x00))
        assertEquals(0xFF.toByte(), VncAuth.reverseBits(0xFF.toByte()))
        assertArrayEquals(byteArrayOf(0x8C.toByte(), 0x46, 0xC6.toByte(), 0, 0, 0, 0, 0), VncAuth.vncKey("1bc"))
    }

    @Test
    fun tantanganHarus16Byte() {
        try {
            VncAuth.response(ByteArray(15), "x")
            fail("seharusnya IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            // diharapkan
        }
    }
}
