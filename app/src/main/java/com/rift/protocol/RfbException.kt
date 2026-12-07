package com.rift.protocol

import com.rift.core.RiftError

/**
 * Kesalahan tingkat protokol RFB. Kesalahan I/O soket tetap berupa [java.io.IOException]
 * dan dipetakan terpisah oleh pemanggil.
 */
sealed class RfbException(message: String, cause: Throwable? = null) : Exception(message, cause) {

    /** Server mengirim data yang melanggar spesifikasi RFB. */
    class ProtocolViolation(message: String) : RfbException(message)

    /** Server menutup koneksi (EOF) di tengah sesi atau handshake. */
    class ConnectionClosed(cause: Throwable? = null) : RfbException("Koneksi ditutup oleh server", cause)

    /** Server menolak koneksi saat handshake dan memberi alasan. */
    class ServerRejected(val reason: String) : RfbException("Server menolak koneksi: $reason")

    /** Server hanya menawarkan tipe keamanan yang belum didukung klien. */
    class UnsupportedSecurity(val offered: List<Int>) :
        RfbException("Tipe keamanan server belum didukung: $offered")

    /** Server mewajibkan password tetapi profil tidak memilikinya. */
    class AuthenticationRequired : RfbException("Server memerlukan password")

    /** Password ditolak server. [reason] hanya tersedia pada RFB 3.8. */
    class AuthenticationFailed(val reason: String?) :
        RfbException(reason?.let { "Autentikasi gagal: $it" } ?: "Autentikasi gagal")

    /** Fitur atau versi protokol yang valid tetapi belum didukung. */
    class Unsupported(message: String) : RfbException(message)
}

/** Memetakan kesalahan protokol ke [RiftError] yang dikonsumsi UI. */
fun RfbException.toRiftError(): RiftError = when (this) {
    is RfbException.ProtocolViolation -> RiftError.Protocol(message.orEmpty())
    is RfbException.ConnectionClosed -> RiftError.Network(message.orEmpty(), cause)
    is RfbException.ServerRejected -> RiftError.Protocol(message.orEmpty())
    is RfbException.UnsupportedSecurity -> RiftError.Unsupported(message.orEmpty())
    is RfbException.AuthenticationRequired -> RiftError.Authentication(message.orEmpty())
    is RfbException.AuthenticationFailed -> RiftError.Authentication(message.orEmpty())
    is RfbException.Unsupported -> RiftError.Unsupported(message.orEmpty())
}
