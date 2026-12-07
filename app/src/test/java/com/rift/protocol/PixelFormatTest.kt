package com.rift.protocol

import com.rift.jvmtesting.bytes
import com.rift.jvmtesting.bytesOf
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PixelFormatTest {

    private val wire = bytesOf(32, 24, 0, 1, 0, 255, 0, 255, 0, 255, 0, 8, 16, 0, 0, 0)

    @Test
    fun rgbx8888_formatKawatSesuaiSpesifikasi() {
        val out = bytes { PixelFormat.RGBX8888.writeTo(this) }
        assertEquals(PixelFormat.WIRE_SIZE, out.size)
        assertArrayEquals(wire, out)
    }

    @Test
    fun bacaMenghasilkanNilaiSama() {
        val parsed = PixelFormat.readFrom(DataInputStream(ByteArrayInputStream(wire)))
        assertEquals(PixelFormat.RGBX8888, parsed)
        assertEquals(4, parsed.bytesPerPixel)
    }

    @Test
    fun formatBigEndian16Bit() {
        // RGB565 big-endian khas server lama
        val raw = bytesOf(16, 16, 1, 1, 0, 31, 0, 63, 0, 31, 11, 5, 0, 0, 0, 0)
        val parsed = PixelFormat.readFrom(DataInputStream(ByteArrayInputStream(raw)))
        assertEquals(PixelFormat(16, 16, true, true, 31, 63, 31, 11, 5, 0), parsed)
        assertArrayEquals(raw, bytes { parsed.writeTo(this) })
    }
}
