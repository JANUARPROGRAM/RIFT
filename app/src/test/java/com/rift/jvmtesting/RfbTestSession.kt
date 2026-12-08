package com.rift.jvmtesting

import com.rift.network.TcpConnector
import com.rift.protocol.RfbClient
import com.rift.protocol.RfbConfig
import com.rift.protocol.RfbException
import com.rift.protocol.RfbListener
import com.rift.protocol.ServerInfo
import java.io.DataInputStream
import java.io.DataOutputStream
import org.junit.Assert.fail

/**
 * Sesi RFB 3.8 tanpa autentikasi terhadap server palsu: server menjalankan handshake standar
 * lalu [serverScript] mengirim data uji. [clientBlock] berjalan setelah handshake.
 */
fun runRfbSession(
    config: RfbConfig = RfbConfig(autoRequestUpdates = false),
    listener: RfbListener,
    width: Int = 640,
    height: Int = 480,
    serverScript: (DataOutputStream) -> Unit,
    clientBlock: (RfbClient, ServerInfo) -> Unit,
) {
    ScriptedServer { i: DataInputStream, o: DataOutputStream ->
        o.writeAscii("RFB 003.008\n"); o.flush()
        i.expectBytes("RFB 003.008\n".toByteArray(), "versi")
        o.write(byteArrayOf(1, 1)); o.flush()
        i.expectBytes(bytesOf(1), "None")
        o.writeInt(0); o.flush()
        i.expectBytes(bytesOf(1), "ClientInit")
        o.writeShort(width); o.writeShort(height)
        com.rift.protocol.PixelFormat.RGBX8888.writeTo(o)
        o.writeInt(4); o.write("uji!".toByteArray()); o.flush()
        i.expectBytes(expectedSetupMessages(config.encodings), "SetPixelFormat+SetEncodings")
        serverScript(o)
        o.flush()
    }.use { server ->
        val socket = TcpConnector.connect("127.0.0.1", server.port, 3_000)
        socket.soTimeout = 5_000
        val client = RfbClient(socket.getInputStream(), socket.getOutputStream(), config, listener)
        try {
            clientBlock(client, client.handshake())
        } finally {
            client.close()
        }
        server.awaitCompletion()
    }
}

/** Menjalankan loop sampai server menutup koneksi (diharapkan setelah skrip server selesai). */
fun RfbClient.runUntilServerCloses() {
    try {
        runLoop()
        fail("runLoop seharusnya berakhir karena server menutup koneksi")
    } catch (e: RfbException.ConnectionClosed) {
        // diharapkan
    }
}

/** Satu FramebufferUpdate berisi persegi-persegi yang sudah dikodekan [rects]. */
fun DataOutputStream.writeUpdate(count: Int, rects: ByteArray) {
    writeByte(0); writeByte(0); writeShort(count); write(rects)
}

fun DataOutputStream.writeRectHeader(x: Int, y: Int, w: Int, h: Int, encoding: Int) {
    writeShort(x); writeShort(y); writeShort(w); writeShort(h); writeInt(encoding)
}
