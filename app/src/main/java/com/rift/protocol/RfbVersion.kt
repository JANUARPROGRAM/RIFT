package com.rift.protocol

/** Versi protokol RFB, dikirim sebagai 12 byte ASCII `RFB xxx.yyy\n` (RFC 6143 bagian 7.1.1). */
data class RfbVersion(val major: Int, val minor: Int) {

    fun toWire(): ByteArray = "RFB %03d.%03d\n".format(major, minor).toByteArray(Charsets.US_ASCII)

    /**
     * Versi yang dipakai klien untuk menjawab server: 3.3, 3.7, atau 3.8.
     * Versi tidak resmi dipetakan sesuai RFC 6143: 3.4 sampai 3.6 dianggap 3.3,
     * dan versi di atas 3.8 (mis. 3.889 milik Apple) dianggap 3.8.
     */
    fun negotiated(): RfbVersion {
        if (major != 3) throw RfbException.Unsupported("Versi RFB $major.$minor tidak didukung")
        return when {
            minor >= 8 -> V3_8
            minor == 7 -> V3_7
            else -> V3_3
        }
    }

    companion object {
        const val WIRE_SIZE = 12
        val V3_3 = RfbVersion(3, 3)
        val V3_7 = RfbVersion(3, 7)
        val V3_8 = RfbVersion(3, 8)

        private val pattern = Regex("^RFB (\\d{3})\\.(\\d{3})\n$")

        fun parse(bytes: ByteArray): RfbVersion {
            val text = String(bytes, Charsets.ISO_8859_1)
            val match = pattern.matchEntire(text)
                ?: throw RfbException.ProtocolViolation("Sapaan versi RFB tidak valid (bukan server VNC?)")
            return RfbVersion(match.groupValues[1].toInt(), match.groupValues[2].toInt())
        }
    }
}
