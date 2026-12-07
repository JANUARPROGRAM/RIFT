package com.rift.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionValidatorTest {

    private fun errors(name: String = "Kantor", host: String = "192.168.1.10", port: String = "5901"): ValidationErrors {
        val outcome = ConnectionValidator.validate(name, host, port)
        assertTrue("seharusnya tidak valid", outcome is ValidationOutcome.Invalid)
        return (outcome as ValidationOutcome.Invalid).errors
    }

    private fun valid(name: String, host: String, port: String): ValidatedInput {
        val outcome = ConnectionValidator.validate(name, host, port)
        assertTrue("seharusnya valid: $outcome", outcome is ValidationOutcome.Valid)
        return (outcome as ValidationOutcome.Valid).input
    }

    @Test
    fun masukanValid_dinormalisasi() {
        assertEquals(ValidatedInput("Kantor", "192.168.1.10", 5901), valid("  Kantor ", " 192.168.1.10 ", " 5901 "))
    }

    @Test
    fun hostnameDanIpv6Valid() {
        assertEquals("pc-rumah.local", valid("a", "pc-rumah.local", "5900").host)
        assertEquals("termux", valid("a", "termux", "5900").host)
        assertEquals("::1", valid("a", "::1", "5900").host)
        assertEquals("fe80::1%wlan0", valid("a", "fe80::1%wlan0", "5900").host)
        assertEquals("2001:db8::10", valid("a", "[2001:db8::10]", "5900").host)
    }

    @Test
    fun namaKosongDanTerlaluPanjang() {
        assertEquals(NameError.EMPTY, errors(name = "   ").name)
        assertEquals(NameError.TOO_LONG, errors(name = "x".repeat(61)).name)
        assertEquals(null, errors(host = "").name)
    }

    @Test
    fun hostTidakValid() {
        assertEquals(HostError.EMPTY, errors(host = " ").host)
        for (bad in listOf("256.1.1.1", "1.2.3", "1.2.3.4.5", "-a.com", "a..b", "host:5901", "host name", "12345", "::zz")) {
            assertEquals("host '$bad'", HostError.INVALID, errors(host = bad).host)
        }
    }

    @Test
    fun portTidakValid() {
        assertEquals(PortError.EMPTY, errors(port = "").port)
        assertEquals(PortError.NOT_A_NUMBER, errors(port = "59a1").port)
        assertEquals(PortError.NOT_A_NUMBER, errors(port = "-1").port)
        assertEquals(PortError.OUT_OF_RANGE, errors(port = "0").port)
        assertEquals(PortError.OUT_OF_RANGE, errors(port = "65536").port)
        assertEquals(PortError.NOT_A_NUMBER, errors(port = "99999999999").port)
    }

    @Test
    fun batasPortDiterima() {
        assertEquals(1, valid("a", "h", "1").port)
        assertEquals(65535, valid("a", "h", "65535").port)
    }

    @Test
    fun semuaKolomSalah_semuaKesalahanDilaporkan() {
        val e = errors(name = "", host = "", port = "")
        assertEquals(NameError.EMPTY, e.name)
        assertEquals(HostError.EMPTY, e.host)
        assertEquals(PortError.EMPTY, e.port)
    }
}
