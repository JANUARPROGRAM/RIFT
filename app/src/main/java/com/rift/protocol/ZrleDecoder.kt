package com.rift.protocol

import java.io.DataInputStream
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * Dekoder encoding ZRLE (RFC 6143 bagian 7.7.6). Seluruh sesi memakai satu aliran zlib yang
 * berlanjut antar persegi, jadi [Inflater] dipertahankan selama koneksi dan tidak pernah direset.
 * Tidak thread-safe: hanya dipakai thread [RfbClient.runLoop].
 */
internal class ZrleDecoder(
    private val input: DataInputStream,
    private val listener: RfbListener,
) {
    private var inflater: Inflater? = null
    private var compressed = ByteArray(0)
    private val chunk = ByteArray(CHUNK_BYTES)
    private var chunkPos = 0
    private var chunkLen = 0
    private val tile = ByteArray(TILE * TILE * BPP)
    private val palette = IntArray(MAX_PALETTE)

    fun decode(x: Int, y: Int, w: Int, h: Int) {
        val length = input.readInt()
        if (length < 0 || length > MAX_COMPRESSED_BYTES) {
            throw RfbException.ProtocolViolation("Panjang data ZRLE tidak wajar: $length")
        }
        if (compressed.size < length) compressed = ByteArray(length)
        input.readFully(compressed, 0, length)
        val zlib = inflater ?: Inflater().also { inflater = it }
        zlib.setInput(compressed, 0, length)
        chunkPos = 0
        chunkLen = 0

        var ty = 0
        while (ty < h) {
            val th = minOf(TILE, h - ty)
            var tx = 0
            while (tx < w) {
                decodeTile(x + tx, y + ty, minOf(TILE, w - tx), th)
                tx += TILE
            }
            ty += TILE
        }
    }

    /** Melepas memori native zlib. Dipanggil thread loop saat sesi berakhir. */
    fun release() {
        inflater?.end()
        inflater = null
    }

    private fun decodeTile(x: Int, y: Int, w: Int, h: Int) {
        val sub = nextByte()
        val pixels = w * h
        when {
            sub == 0 -> {
                for (i in 0 until pixels) putColor(tile, i * BPP, readCpixel())
                listener.onRawRows(x, y, w, h, tile, 0)
            }
            sub == 1 -> listener.onFillRect(x, y, w, h, readCpixel())
            sub in 2..16 -> {
                readPalette(sub)
                val bits = when {
                    sub == 2 -> 1
                    sub <= 4 -> 2
                    else -> 4
                }
                val mask = (1 shl bits) - 1
                for (row in 0 until h) {
                    var current = 0
                    var left = 0
                    for (col in 0 until w) {
                        if (left == 0) {
                            current = nextByte()
                            left = 8
                        }
                        left -= bits
                        val index = (current ushr left) and mask
                        if (index >= sub) throw RfbException.ProtocolViolation("Indeks palet ZRLE di luar rentang")
                        putColor(tile, (row * w + col) * BPP, palette[index])
                    }
                }
                listener.onRawRows(x, y, w, h, tile, 0)
            }
            sub == 128 -> {
                var done = 0
                while (done < pixels) {
                    val color = readCpixel()
                    done = putRun(done, pixels, color, readRunLength())
                }
                listener.onRawRows(x, y, w, h, tile, 0)
            }
            sub >= 130 -> {
                val size = sub - 128
                readPalette(size)
                var done = 0
                while (done < pixels) {
                    val raw = nextByte()
                    val index = raw and 0x7F
                    if (index >= size) throw RfbException.ProtocolViolation("Indeks palet RLE ZRLE di luar rentang")
                    val run = if (raw and 0x80 != 0) readRunLength() else 1
                    done = putRun(done, pixels, palette[index], run)
                }
                listener.onRawRows(x, y, w, h, tile, 0)
            }
            else -> throw RfbException.ProtocolViolation("Sub-encoding ZRLE tidak valid: $sub")
        }
    }

    private fun putRun(start: Int, total: Int, color: Int, run: Int): Int {
        if (start + run > total) throw RfbException.ProtocolViolation("Run ZRLE melewati batas ubin")
        for (i in start until start + run) putColor(tile, i * BPP, color)
        return start + run
    }

    private fun readPalette(size: Int) {
        for (i in 0 until size) palette[i] = readCpixel()
    }

    /** Panjang run: 1 ditambah jumlah byte, berlanjut selama byte bernilai 255. */
    private fun readRunLength(): Int {
        var length = 1
        var b: Int
        do {
            b = nextByte()
            length += b
        } while (b == 255)
        return length
    }

    /** CPIXEL 3 byte (R, G, B) untuk format RGBX8888: bit signifikan hanya di 3 byte terendah. */
    private fun readCpixel(): Int {
        val r = nextByte()
        val g = nextByte()
        val b = nextByte()
        return r or (g shl 8) or (b shl 16) or (0xFF shl 24)
    }

    private fun nextByte(): Int {
        if (chunkPos == chunkLen) refill()
        return chunk[chunkPos++].toInt() and 0xFF
    }

    private fun refill() {
        val zlib = checkNotNull(inflater)
        val produced = try {
            zlib.inflate(chunk)
        } catch (e: DataFormatException) {
            throw RfbException.ProtocolViolation("Aliran zlib ZRLE rusak: ${e.message}")
        }
        if (produced == 0) throw RfbException.ProtocolViolation("Data ZRLE terpotong")
        chunkPos = 0
        chunkLen = produced
    }

    private companion object {
        const val TILE = 64
        const val BPP = 4
        /** Palet RLE (sub-encoding 130..255) dapat memuat hingga 127 warna; palet packed maksimum 16. */
        const val MAX_PALETTE = 127
        const val CHUNK_BYTES = 8192
        const val MAX_COMPRESSED_BYTES = 64 * 1024 * 1024
    }
}
