package com.rift.network

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.UnknownHostException

/** Membuka soket TCP untuk sesi RFB. Murni JVM; dipanggil dari thread latar, tidak pernah dari UI. */
object TcpConnector {

    /**
     * Soket terhubung dengan TCP_NODELAY (latensi input rendah) dan keep-alive TCP aktif.
     * Tidak ada read timeout di sini: pemanggil mengaturnya selama handshake lalu mengembalikannya ke 0,
     * karena server yang diam tanpa perubahan layar adalah keadaan normal.
     *
     * @throws UnknownHostException bila [host] tidak dapat di-resolve.
     * @throws IOException bila koneksi gagal atau melewati [connectTimeoutMs].
     */
    fun connect(host: String, port: Int, connectTimeoutMs: Int): Socket {
        val address = InetSocketAddress(host, port)
        if (address.isUnresolved) throw UnknownHostException(host)
        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.connect(address, connectTimeoutMs)
            return socket
        } catch (e: IOException) {
            try {
                socket.close()
            } catch (closeError: IOException) {
                e.addSuppressed(closeError)
            }
            throw e
        }
    }
}
