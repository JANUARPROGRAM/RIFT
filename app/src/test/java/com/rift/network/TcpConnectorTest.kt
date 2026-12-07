package com.rift.network

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TcpConnectorTest {

    @Test(timeout = 10_000)
    fun terhubungDenganNoDelayDanKeepAlive() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            TcpConnector.connect("127.0.0.1", server.localPort, 2_000).use { socket ->
                assertTrue(socket.isConnected)
                assertTrue(socket.tcpNoDelay)
                assertTrue(socket.keepAlive)
                assertEquals("tidak ada read timeout bawaan", 0, socket.soTimeout)
            }
        }
    }

    @Test(timeout = 10_000)
    fun portTertutup_melemparIOException() {
        val closedPort = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        try {
            TcpConnector.connect("127.0.0.1", closedPort, 2_000).close()
            fail("seharusnya gagal terhubung")
        } catch (e: IOException) {
            // diharapkan: ConnectException (connection refused)
        }
    }

    @Test(timeout = 10_000)
    fun readTimeoutHandshakeDapatDiaturPemanggil() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            TcpConnector.connect("127.0.0.1", server.localPort, 2_000).use { socket ->
                socket.soTimeout = 200
                try {
                    socket.getInputStream().read() // server menerima koneksi tetapi diam
                    fail("seharusnya timeout")
                } catch (e: SocketTimeoutException) {
                    // diharapkan
                }
            }
        }
    }
}
