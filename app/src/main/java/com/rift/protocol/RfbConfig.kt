package com.rift.protocol

/** Encoding RFB (RFC 6143 bagian 7.7 dan 7.8). */
object RfbEncoding {
    const val RAW = 0
    const val COPY_RECT = 1
    const val HEXTILE = 5
    const val ZRLE = 16
    const val CURSOR = -239
    const val DESKTOP_SIZE = -223

    /** Semua encoding yang didekode klien. */
    val SUPPORTED: Set<Int> = setOf(RAW, COPY_RECT, HEXTILE, ZRLE, CURSOR, DESKTOP_SIZE)

    /**
     * Urutan preferensi default yang diiklankan ke server (server memilih encoding pertama
     * dalam daftar ini yang cocok untuk tiap area): CopyRect murah, lalu ZRLE dan Hextile
     * terkompresi, Raw sebagai cadangan wajib, lalu pseudo-encoding kursor dan ukuran desktop.
     */
    val DEFAULT: List<Int> = listOf(COPY_RECT, ZRLE, HEXTILE, RAW, CURSOR, DESKTOP_SIZE)
}

/**
 * Pengaturan satu sesi RFB.
 *
 * @property password password VNC, atau null bila server tidak memakai autentikasi.
 * @property shared true bila sesi boleh berbagi desktop dengan klien lain.
 * @property autoRequestUpdates klien otomatis meminta update inkremental setelah tiap update.
 * @property maxBandBytes batas memori buffer baca per pita piksel Raw.
 * @property encodings encoding yang diiklankan, berurutan menurut preferensi. Wajib memuat
 *   [RfbEncoding.RAW] dan [RfbEncoding.DESKTOP_SIZE]; server yang mengirim encoding di luar
 *   daftar ini dianggap melanggar protokol.
 */
data class RfbConfig(
    val password: String? = null,
    val shared: Boolean = true,
    val autoRequestUpdates: Boolean = true,
    val maxBandBytes: Int = 1 shl 20,
    val encodings: List<Int> = RfbEncoding.DEFAULT,
) {
    init {
        require(maxBandBytes >= PixelFormat.RGBX8888.bytesPerPixel) { "maxBandBytes terlalu kecil" }
        require(encodings.all { it in RfbEncoding.SUPPORTED }) { "Encoding tidak didukung: $encodings" }
        require(RfbEncoding.RAW in encodings) { "Encoding Raw wajib diiklankan" }
        require(RfbEncoding.DESKTOP_SIZE in encodings) { "DesktopSize wajib diiklankan" }
        require(encodings.toSet().size == encodings.size) { "Encoding duplikat: $encodings" }
    }
}

/** Informasi server hasil handshake. */
data class ServerInfo(
    val protocol: RfbVersion,
    val securityType: Int,
    val name: String,
    val width: Int,
    val height: Int,
    val nativePixelFormat: PixelFormat,
) {
    /** true bila sesi lolos tanpa autentikasi password (tipe keamanan None). */
    val isUnauthenticated: Boolean get() = securityType == RfbClient.SECURITY_NONE
}
