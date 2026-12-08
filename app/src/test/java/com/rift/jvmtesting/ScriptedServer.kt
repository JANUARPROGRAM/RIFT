package com.rift.jvmtesting

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket

/**
 * Server RFB palsu di soket loopback sungguhan. [script] berperan sebagai server: ia membaca
 * apa yang dikirim klien dan menulis balasan. Pelanggaran `expect*` di thread server
 * dilaporkan ulang oleh [awaitCompletion] di thread tes.
 */
class ScriptedServer(private val script: (DataInputStream, DataOutputStream) -> Unit) : Closeable {

    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    @Volatile private var failure: Throwable? = null

    val port: Int get() = server.localPort

    private val thread = Thread {
        try {
            server.accept().use { socket ->
                val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
                val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
                script(input, output)
                output.flush()
            }
        } catch (t: Throwable) {
            failure = t
        }
    }.apply {
        isDaemon = true
        start()
    }

    fun awaitCompletion(timeoutMs: Long = 5_000) {
        thread.join(timeoutMs)
        check(!thread.isAlive) { "Skrip server belum selesai dalam $timeoutMs ms" }
        failure?.let { throw AssertionError("Skrip server gagal: $it", it) }
    }

    override fun close() = server.close()
}

fun DataInputStream.expectBytes(expected: ByteArray, what: String) {
    val actual = ByteArray(expected.size)
    readFully(actual)
    if (!actual.contentEquals(expected)) {
        throw AssertionError("$what: diharapkan ${expected.hex()} tetapi klien mengirim ${actual.hex()}")
    }
}

fun DataOutputStream.writeAscii(text: String) = write(text.toByteArray(Charsets.US_ASCII))

fun DataOutputStream.writeReason(text: String) {
    val bytes = text.toByteArray(Charsets.UTF_8)
    writeInt(bytes.size)
    write(bytes)
}

fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

fun bytesOf(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

fun bytes(block: DataOutputStream.() -> Unit): ByteArray {
    val buffer = ByteArrayOutputStream()
    DataOutputStream(buffer).use { it.block() }
    return buffer.toByteArray()
}

/** SetPixelFormat(RGBX8888) + SetEncodings(encodings) persis seperti spesifikasi RFC 6143. */
fun expectedSetupMessages(encodings: List<Int>): ByteArray = bytes {
    write(bytesOf(0, 0, 0, 0)) // SetPixelFormat + padding
    write(bytesOf(32, 24, 0, 1)) // bpp, depth, little-endian, true colour
    write(bytesOf(0, 255, 0, 255, 0, 255)) // max R, G, B
    write(bytesOf(0, 8, 16)) // shift R, G, B
    write(bytesOf(0, 0, 0)) // padding
    writeByte(2); writeByte(0); writeShort(encodings.size) // SetEncodings
    encodings.forEach { writeInt(it) }
}

val EXPECTED_SETUP_MESSAGES: ByteArray = expectedSetupMessages(com.rift.protocol.RfbEncoding.DEFAULT)
