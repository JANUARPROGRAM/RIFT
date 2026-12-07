package com.rift.protocol

import java.io.DataInput
import java.io.DataOutput

/** Format piksel RFB (16 byte pada kawat, RFC 6143 bagian 7.4). */
data class PixelFormat(
    val bitsPerPixel: Int,
    val depth: Int,
    val bigEndian: Boolean,
    val trueColour: Boolean,
    val redMax: Int,
    val greenMax: Int,
    val blueMax: Int,
    val redShift: Int,
    val greenShift: Int,
    val blueShift: Int,
) {
    val bytesPerPixel: Int get() = bitsPerPixel / 8

    fun writeTo(out: DataOutput) {
        out.writeByte(bitsPerPixel)
        out.writeByte(depth)
        out.writeByte(if (bigEndian) 1 else 0)
        out.writeByte(if (trueColour) 1 else 0)
        out.writeShort(redMax)
        out.writeShort(greenMax)
        out.writeShort(blueMax)
        out.writeByte(redShift)
        out.writeByte(greenShift)
        out.writeByte(blueShift)
        out.write(ByteArray(PADDING_BYTES))
    }

    companion object {
        const val WIRE_SIZE = 16
        private const val PADDING_BYTES = 3

        /**
         * Format yang diminta RIFT: 32 bpp, little-endian, R=bit 0..7, G=8..15, B=16..23.
         * Urutan byte di memori menjadi R, G, B, X sehingga dapat diunggah langsung sebagai
         * tekstur GL_RGBA/GL_UNSIGNED_BYTE (byte X adalah padding; renderer mengabaikan alfa).
         */
        val RGBX8888 = PixelFormat(
            bitsPerPixel = 32, depth = 24, bigEndian = false, trueColour = true,
            redMax = 255, greenMax = 255, blueMax = 255,
            redShift = 0, greenShift = 8, blueShift = 16,
        )

        fun readFrom(input: DataInput): PixelFormat {
            val bpp = input.readUnsignedByte()
            val depth = input.readUnsignedByte()
            val bigEndian = input.readUnsignedByte() != 0
            val trueColour = input.readUnsignedByte() != 0
            val redMax = input.readUnsignedShort()
            val greenMax = input.readUnsignedShort()
            val blueMax = input.readUnsignedShort()
            val redShift = input.readUnsignedByte()
            val greenShift = input.readUnsignedByte()
            val blueShift = input.readUnsignedByte()
            input.readFully(ByteArray(PADDING_BYTES))
            return PixelFormat(bpp, depth, bigEndian, trueColour, redMax, greenMax, blueMax, redShift, greenShift, blueShift)
        }
    }
}
