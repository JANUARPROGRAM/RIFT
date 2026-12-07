package com.rift.core

/**
 * Kesalahan domain RIFT. Pengecualian framework dipetakan ke tipe ini di batas
 * lapisan (network/protocol) sehingga UI hanya berurusan dengan kategori yang jelas.
 */
sealed interface RiftError {
    val message: String

    /** Kegagalan soket/jaringan (host tidak terjangkau, koneksi terputus). */
    data class Network(override val message: String, val cause: Throwable? = null) : RiftError

    /** Server melanggar atau tidak mendukung bagian protokol RFB yang diperlukan. */
    data class Protocol(override val message: String) : RiftError

    /** Autentikasi ditolak server. */
    data class Authentication(override val message: String) : RiftError

    /** Operasi melewati batas waktu. */
    data class Timeout(override val message: String) : RiftError

    /** Data yang diminta tidak ada (mis. profil sudah dihapus). */
    data class NotFound(override val message: String) : RiftError

    /** Fitur belum didukung (mis. encoding yang tidak dinegosiasikan). */
    data class Unsupported(override val message: String) : RiftError

    /** Kesalahan tak terduga; selalu sertakan penyebab asli. */
    data class Unknown(override val message: String, val cause: Throwable) : RiftError
}

/** Hasil operasi yang dapat gagal dengan [RiftError] yang tertipe. */
sealed interface RiftResult<out T> {
    data class Success<T>(val value: T) : RiftResult<T>
    data class Failure(val error: RiftError) : RiftResult<Nothing>
}
