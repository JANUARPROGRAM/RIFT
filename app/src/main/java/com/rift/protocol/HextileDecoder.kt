package com.rift.protocol

import java.io.DataInputStream

/** Dekoder encoding Hextile (RFC 6143 bagian 7.7.4): ubin 16x16, warna latar/depan bertahan antar ubin. */
internal class HextileDecoder(
    private val input: DataInputStream,
    private val listener: RfbListener,
) {
    private val tile = ByteArray(TILE * TILE * BPP)

    fun decode(x: Int, y: Int, w: Int, h: Int) {
        var background = 0
        var foreground = 0
        var ty = 0
        while (ty < h) {
            val th = minOf(TILE, h - ty)
            var tx = 0
            while (tx < w) {
                val tw = minOf(TILE, w - tx)
                val sub = input.readUnsignedByte()
                if (sub and RAW != 0) {
                    input.readFully(tile, 0, tw * th * BPP)
                    listener.onRawRows(x + tx, y + ty, tw, th, tile, 0)
                } else {
                    if (sub and BACKGROUND != 0) background = readColor()
                    if (sub and FOREGROUND != 0) foreground = readColor()
                    val count = if (sub and ANY_SUBRECTS != 0) input.readUnsignedByte() else 0
                    if (count == 0) {
                        listener.onFillRect(x + tx, y + ty, tw, th, background)
                    } else {
                        fill(tile, tw * th, background)
                        val coloured = sub and COLOURED != 0
                        repeat(count) {
                            val color = if (coloured) readColor() else foreground
                            val xy = input.readUnsignedByte()
                            val wh = input.readUnsignedByte()
                            val sx = xy ushr 4
                            val sy = xy and 0x0F
                            val sw = (wh ushr 4) + 1
                            val sh = (wh and 0x0F) + 1
                            if (sx + sw > tw || sy + sh > th) {
                                throw RfbException.ProtocolViolation("Subrect Hextile di luar ubin")
                            }
                            for (row in sy until sy + sh) for (col in sx until sx + sw) {
                                putColor(tile, (row * tw + col) * BPP, color)
                            }
                        }
                        listener.onRawRows(x + tx, y + ty, tw, th, tile, 0)
                    }
                }
                tx += TILE
            }
            ty += TILE
        }
    }

    private fun readColor(): Int {
        val b0 = input.readUnsignedByte()
        val b1 = input.readUnsignedByte()
        val b2 = input.readUnsignedByte()
        val b3 = input.readUnsignedByte()
        return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
    }

    private companion object {
        const val TILE = 16
        const val BPP = 4
        const val RAW = 1
        const val BACKGROUND = 2
        const val FOREGROUND = 4
        const val ANY_SUBRECTS = 8
        const val COLOURED = 16
    }
}

/** Menulis [color] (urutan memori little-endian) pada [offset]. */
internal fun putColor(dst: ByteArray, offset: Int, color: Int) {
    dst[offset] = color.toByte()
    dst[offset + 1] = (color ushr 8).toByte()
    dst[offset + 2] = (color ushr 16).toByte()
    dst[offset + 3] = (color ushr 24).toByte()
}

internal fun fill(dst: ByteArray, pixels: Int, color: Int) {
    for (i in 0 until pixels) putColor(dst, i * 4, color)
}
