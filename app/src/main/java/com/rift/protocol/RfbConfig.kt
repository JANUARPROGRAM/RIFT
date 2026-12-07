package com.rift.protocol

/** Encoding RFB (RFC 6143 bagian 7.7 dan 7.8). */
object RfbEncoding {
    const val RAW = 0
    const val COPY_RECT = 1
    const val DESKTOP_SIZE = -223

    /** Urutan preferensi yang diiklankan ke server; hanya yang benar-benar didekode klien. */
    val SUPPORTED: List<Int> = listOf(COPY_RECT, RAW, DESKTOP_SIZE)
}

/**
 * Pengaturan satu sesi RFB.
 *
 * @property password password VNC, atau null bila server tidak memakai autentikasi.
 * @property shared true bila sesi boleh berbagi desktop dengan klien lain.
 * @property autoRequestUpdates klien otomatis meminta update inkremental setelah tiap update.
 * @property maxBandBytes batas memori buffer baca per pita piksel Raw.
 */
data class RfbConfig(
    val password: String? = null,
    val shared: Boolean = true,
    val autoRequestUpdates: Boolean = true,
    val maxBandBytes: Int = 1 shl 20,
) {
    init {
        require(maxBandBytes >= PixelFormat.RGBX8888.bytesPerPixel) { "maxBandBytes terlalu kecil" }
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
