package com.rift.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class RfbVersionTest {

    private fun parse(text: String) = RfbVersion.parse(text.toByteArray(Charsets.ISO_8859_1))

    @Test
    fun parseVersiResmi() {
        assertEquals(RfbVersion(3, 3), parse("RFB 003.003\n"))
        assertEquals(RfbVersion(3, 7), parse("RFB 003.007\n"))
        assertEquals(RfbVersion(3, 8), parse("RFB 003.008\n"))
    }

    @Test
    fun versiTidakResmiDipetakanSesuaiRfc() {
        assertEquals(RfbVersion.V3_3, parse("RFB 003.005\n").negotiated())
        assertEquals(RfbVersion.V3_3, parse("RFB 003.006\n").negotiated())
        assertEquals(RfbVersion.V3_7, parse("RFB 003.007\n").negotiated())
        assertEquals(RfbVersion.V3_8, parse("RFB 003.889\n").negotiated()) // Apple Screen Sharing
    }

    @Test
    fun majorSelainTigaDitolak() {
        try {
            parse("RFB 004.000\n").negotiated()
            fail("seharusnya Unsupported")
        } catch (e: RfbException.Unsupported) {
            // diharapkan
        }
    }

    @Test
    fun sapaanTidakValidDitolak() {
        for (bad in listOf("SSH-2.0-OpenSSH\n", "RFB 3.8\n", "RFB 003.008", "rfb 003.008\n", "RFB 003.00x\n", "")) {
            try {
                parse(bad)
                fail("seharusnya ProtocolViolation untuk '$bad'")
            } catch (e: RfbException.ProtocolViolation) {
                // diharapkan
            }
        }
    }

    @Test
    fun toWire() {
        assertArrayEquals("RFB 003.008\n".toByteArray(), RfbVersion.V3_8.toWire())
        assertArrayEquals("RFB 003.003\n".toByteArray(), RfbVersion.V3_3.toWire())
        assertEquals(RfbVersion.WIRE_SIZE, RfbVersion.V3_7.toWire().size)
    }
}
