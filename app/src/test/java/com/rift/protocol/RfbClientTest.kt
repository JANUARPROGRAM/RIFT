package com.rift.protocol

import com.rift.jvmtesting.EXPECTED_SETUP_MESSAGES
import com.rift.jvmtesting.ScriptedServer
import com.rift.jvmtesting.bytes
import com.rift.jvmtesting.bytesOf
import com.rift.jvmtesting.expectBytes
import com.rift.jvmtesting.writeAscii
import com.rift.jvmtesting.writeReason
import com.rift.network.TcpConnector
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Tes klien RFB terhadap server palsu pada soket loopback sungguhan. */
class RfbClientTest {

    // Vektor DES dari VncAuthTest: tantangan 00..0f dan password "abc".
    private val challenge = ByteArray(16) { it.toByte() }
    private val responseForAbc = "9c22b4f2088c3465a1562c4b9d6edb04".chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private class Events : RfbListener {
        val log = mutableListOf<String>()
        val rawBands = mutableListOf<Triple<Int, Int, ByteArray>>() // y, rows, data
        override fun onDesktopSize(width: Int, height: Int) { log += "size:${width}x$height" }
        override fun onUpdateStart(rectCount: Int) { log += "start:$rectCount" }
        override fun onRawRows(x: Int, y: Int, width: Int, rows: Int, pixels: ByteArray, offset: Int) {
            log += "raw:$x,$y,${width}x$rows"
            rawBands += Triple(y, rows, pixels.copyOfRange(offset, offset + width * rows * 4))
        }
        override fun onCopyRect(dstX: Int, dstY: Int, width: Int, height: Int, srcX: Int, srcY: Int) {
            log += "copy:$dstX,$dstY,${width}x$height<-$srcX,$srcY"
        }
        override fun onUpdateEnd() { log += "end" }
        override fun onBell() { log += "bell" }
        override fun onServerCutText(text: String) { log += "cut:$text" }
    }

    private fun DataOutputStream.serverInit(w: Int = 640, h: Int = 480, name: String = "uji") {
        writeShort(w)
        writeShort(h)
        PixelFormat.RGBX8888.writeTo(this)
        val n = name.toByteArray()
        writeInt(n.size)
        write(n)
    }

    private fun DataInputStream.expectSetup() = expectBytes(EXPECTED_SETUP_MESSAGES, "SetPixelFormat+SetEncodings")

    private fun DataInputStream.expectUpdateRequest(incremental: Boolean, w: Int, h: Int) =
        expectBytes(
            bytes { writeByte(3); writeByte(if (incremental) 1 else 0); writeShort(0); writeShort(0); writeShort(w); writeShort(h) },
            "FramebufferUpdateRequest",
        )

    /** Menjalankan [client] terhadap server skrip; [block] menerima klien yang belum handshake. */
    private fun withServer(
        config: RfbConfig = RfbConfig(),
        events: Events = Events(),
        script: (DataInputStream, DataOutputStream) -> Unit,
        block: (RfbClient) -> Unit,
    ) {
        ScriptedServer(script).use { server ->
            val socket = TcpConnector.connect("127.0.0.1", server.port, 3_000)
            socket.soTimeout = 5_000
            val client = RfbClient(socket.getInputStream(), socket.getOutputStream(), config, events)
            try {
                block(client)
            } finally {
                client.close()
            }
            server.awaitCompletion()
        }
    }

    private inline fun <reified E : RfbException> assertHandshakeFails(
        config: RfbConfig = RfbConfig(),
        noinline script: (DataInputStream, DataOutputStream) -> Unit,
    ): E {
        val caught = AtomicReference<E>()
        withServer(config, script = script) { client ->
            try {
                client.handshake()
                fail("handshake seharusnya gagal dengan ${E::class.simpleName}")
            } catch (e: RfbException) {
                if (e !is E) throw AssertionError("tipe salah: $e", e)
                caught.set(e)
            }
        }
        return caught.get()
    }

    // ------------------------------------------------------------ handshake

    @Test(timeout = 15_000)
    fun rfb38TanpaAutentikasi() {
        var info: ServerInfo? = null
        withServer(script = { i, o ->
            o.writeAscii("RFB 003.008\n"); o.flush()
            i.expectBytes("RFB 003.008\n".toByteArray(), "versi klien")
            o.write(byteArrayOf(1, 1)); o.flush() // 1 tipe: None
            i.expectBytes(bytesOf(1), "pilihan keamanan")
            o.writeInt(0) // SecurityResult OK (3.8 selalu mengirimnya)
            o.flush()
            i.expectBytes(bytesOf(1), "ClientInit shared")
            o.serverInit(800, 600, "Desktop Uji"); o.flush()
            i.expectSetup()
        }) { client -> info = client.handshake() }

        val result = info!!
        assertEquals(RfbVersion.V3_8, result.protocol)
        assertEquals(800, result.width)
        assertEquals(600, result.height)
        assertEquals("Desktop Uji", result.name)
        assertTrue(result.isUnauthenticated)
        assertEquals(PixelFormat.RGBX8888, result.nativePixelFormat)
    }

    @Test(timeout = 15_000)
    fun rfb38VncAuthBerhasil() {
        var info: ServerInfo? = null
        withServer(RfbConfig(password = "abc", shared = false), script = { i, o ->
            o.writeAscii("RFB 003.008\n"); o.flush()
            i.expectBytes("RFB 003.008\n".toByteArray(), "versi")
            o.write(byteArrayOf(2, 1, 2)); o.flush() // None dan VNC
            i.expectBytes(bytesOf(2), "klien harus memilih VNC Auth bila punya password")
            o.write(challenge); o.flush()
            i.expectBytes(responseForAbc, "jawaban tantangan")
            o.writeInt(0); o.flush()
            i.expectBytes(bytesOf(0), "ClientInit tidak berbagi")
            o.serverInit(); o.flush()
            i.expectSetup()
        }) { client -> info = client.handshake() }
        assertFalse(info!!.isUnauthenticated)
    }

    @Test(timeout = 15_000)
    fun passwordSalah38_membawaAlasanServer() {
        val e = assertHandshakeFails<RfbException.AuthenticationFailed>(RfbConfig(password = "abc")) { i, o ->
            o.writeAscii("RFB 003.008\n"); o.flush()
            i.expectBytes("RFB 003.008\n".toByteArray(), "versi")
            o.write(byteArrayOf(1, 2)); o.flush()
            i.expectBytes(bytesOf(2), "pilih VNC")
            o.write(challenge); o.flush()
            i.expectBytes(responseForAbc, "jawaban")
            o.writeInt(1); o.writeReason("Password salah"); o.flush()
        }
        assertEquals("Password salah", e.reason)
    }

    @Test(timeout = 15_000)
    fun rfb37_tanpaAlasanKegagalan() {
        val e = assertHandshakeFails<RfbException.AuthenticationFailed>(RfbConfig(password = "abc")) { i, o ->
            o.writeAscii("RFB 003.007\n"); o.flush()
            i.expectBytes("RFB 003.007\n".toByteArray(), "versi 3.7")
            o.write(byteArrayOf(1, 2)); o.flush()
            i.expectBytes(bytesOf(2), "pilih VNC")
            o.write(challenge); o.flush()
            i.expectBytes(responseForAbc, "jawaban")
            o.writeInt(1); o.flush() // 3.7: tanpa string alasan
        }
        assertNull(e.reason)
    }

    @Test(timeout = 15_000)
    fun rfb37_tipeNoneTanpaSecurityResult() {
        var info: ServerInfo? = null
        withServer(script = { i, o ->
            o.writeAscii("RFB 003.007\n"); o.flush()
            i.expectBytes("RFB 003.007\n".toByteArray(), "versi 3.7")
            o.write(byteArrayOf(1, 1)); o.flush()
            i.expectBytes(bytesOf(1), "pilih None")
            // 3.7 + None: tidak ada SecurityResult; langsung ClientInit
            i.expectBytes(bytesOf(1), "ClientInit")
            o.serverInit(); o.flush()
            i.expectSetup()
        }) { client -> info = client.handshake() }
        assertEquals(RfbVersion.V3_7, info!!.protocol)
    }

    @Test(timeout = 15_000)
    fun rfb33_serverMenentukanTipeKeamanan() {
        var info: ServerInfo? = null
        withServer(RfbConfig(password = "abc"), script = { i, o ->
            o.writeAscii("RFB 003.003\n"); o.flush()
            i.expectBytes("RFB 003.003\n".toByteArray(), "versi 3.3")
            o.writeInt(2) // server memutuskan VNC Auth; klien tidak mengirim pilihan
            o.write(challenge); o.flush()
            i.expectBytes(responseForAbc, "jawaban")
            o.writeInt(0); o.flush()
            i.expectBytes(bytesOf(1), "ClientInit")
            o.serverInit(); o.flush()
            i.expectSetup()
        }) { client -> info = client.handshake() }
        assertEquals(RfbVersion.V3_3, info!!.protocol)
        assertEquals(RfbClient.SECURITY_VNC, info!!.securityType)
    }

    @Test(timeout = 15_000)
    fun versiAppleDianggap38() {
        var info: ServerInfo? = null
        withServer(script = { i, o ->
            o.writeAscii("RFB 003.889\n"); o.flush()
            i.expectBytes("RFB 003.008\n".toByteArray(), "klien menjawab 3.8")
            o.write(byteArrayOf(1, 1)); o.flush()
            i.expectBytes(bytesOf(1), "None")
            o.writeInt(0)
            o.flush()
            i.expectBytes(bytesOf(1), "ClientInit")
            o.serverInit(); o.flush()
            i.expectSetup()
        }) { client -> info = client.handshake() }
        assertEquals(RfbVersion.V3_8, info!!.protocol)
    }

    @Test(timeout = 15_000)
    fun tanpaPassword_memilihNoneBilaDitawarkan() {
        withServer(script = { i, o ->
            o.writeAscii("RFB 003.008\n"); o.flush()
            i.expectBytes("RFB 003.008\n".toByteArray(), "versi")
            o.write(byteArrayOf(2, 2, 1)); o.flush()
            i.expectBytes(bytesOf(1), "tanpa password harus memilih None")
            o.writeInt(0); o.flush()
            i.expectBytes(bytesOf(1), "ClientInit")
            o.serverInit(); o.flush()
            i.expectSetup()
        }) { client -> client.handshake() }
    }

    @Test(timeout = 15_000)
    fun serverMewajibkanPasswordTetapiTidakAda() {
        assertHandshakeFails<RfbException.AuthenticationRequired> { i, o ->
            o.writeAscii("RFB 003.008\n"); o.flush()
            i.expectBytes("RFB 003.008\n".toByteArray(), "versi")
            o.write(byteArrayOf(1, 2)); o.flush()
        }
    }

    @Test(timeout = 15_000)
    fun tipeKeamananTidakDidukung_daftarDilaporkan() {
        val e = assertHandshakeFails<RfbException.UnsupportedSecurity> { i, o ->
            o.writeAscii("RFB 003.008\n"); o.flush()
            i.expectBytes("RFB 003.008\n".toByteArray(), "versi")
            o.write(byteArrayOf(2, 19, 18)); o.flush() // VeNCrypt dan TLS
        }
        assertEquals(listOf(19, 18), e.offered)
    }

    @Test(timeout = 15_000)
    fun serverMenolakDenganAlasan() {
        val e = assertHandshakeFails<RfbException.ServerRejected> { i, o ->
            o.writeAscii("RFB 003.008\n"); o.flush()
            i.expectBytes("RFB 003.008\n".toByteArray(), "versi")
            o.writeByte(0); o.writeReason("Terlalu banyak koneksi"); o.flush()
        }
        assertEquals("Terlalu banyak koneksi", e.reason)
    }

    @Test(timeout = 15_000)
    fun bukanServerVnc_sapaanTidakValid() {
        assertHandshakeFails<RfbException.ProtocolViolation> { _, o ->
            o.writeAscii("SSH-2.0-OpenSSH_9.6\r\n"); o.flush()
        }
    }

    @Test(timeout = 15_000)
    fun namaDesktopTerlaluPanjangDitolak() {
        assertHandshakeFails<RfbException.ProtocolViolation> { i, o ->
            o.writeAscii("RFB 003.008\n"); o.flush()
            i.expectBytes("RFB 003.008\n".toByteArray(), "versi")
            o.write(byteArrayOf(1, 1)); o.flush()
            i.expectBytes(bytesOf(1), "None")
            o.writeInt(0); o.flush()
            i.expectBytes(bytesOf(1), "ClientInit")
            o.writeShort(640); o.writeShort(480); PixelFormat.RGBX8888.writeTo(o)
            o.writeInt(0x7FFFFFFF); o.flush() // klaim 2 GiB nama
        }
    }

    @Test(timeout = 15_000)
    fun koneksiTerputusSaatHandshake() {
        assertHandshakeFails<RfbException.ConnectionClosed> { _, o ->
            o.writeAscii("RFB 003"); o.flush() // putus di tengah sapaan
        }
    }

    // ------------------------------------------------------------ loop update

    /** Handshake 640x480 tanpa autentikasi, lalu [afterHandshake] mengambil alih skrip. */
    private fun fullSession(
        config: RfbConfig = RfbConfig(),
        events: Events,
        afterHandshake: (DataInputStream, DataOutputStream) -> Unit,
        clientBlock: (RfbClient) -> Unit = { it.handshake(); try { it.runLoop(); fail("runLoop seharusnya berakhir dengan pengecualian") } catch (e: RfbException.ConnectionClosed) { /* server menutup */ } },
    ) = withServer(config, events, script = { i, o ->
        o.writeAscii("RFB 003.008\n"); o.flush()
        i.expectBytes("RFB 003.008\n".toByteArray(), "versi")
        o.write(byteArrayOf(1, 1)); o.flush()
        i.expectBytes(bytesOf(1), "None")
        o.writeInt(0); o.flush()
        i.expectBytes(bytesOf(1), "ClientInit")
        o.serverInit(640, 480); o.flush()
        i.expectSetup()
        afterHandshake(i, o)
    }, block = clientBlock)

    @Test(timeout = 15_000)
    fun updateRaw_dibaca_dalamPita_danPermintaanBerikutnyaInkremental() {
        val events = Events()
        val pixels = ByteArray(4 * 3 * 4) { it.toByte() } // persegi 4x3
        fullSession(config = RfbConfig(maxBandBytes = 32), events = events, afterHandshake = { i, o ->
            i.expectUpdateRequest(incremental = false, w = 640, h = 480)
            o.write(bytes {
                writeByte(0); writeByte(0); writeShort(1)
                writeShort(10); writeShort(20); writeShort(4); writeShort(3); writeInt(0)
                write(pixels)
            }); o.flush()
            i.expectUpdateRequest(incremental = true, w = 640, h = 480)
        })

        // 4 piksel * 4 byte = 16 byte per baris; band 32 byte -> 2 baris, lalu 1 baris
        assertEquals(
            listOf("start:1", "raw:10,20,4x2", "raw:10,22,4x1", "end"),
            events.log.takeWhile { it != "bell" },
        )
        assertArrayEquals(pixels.copyOfRange(0, 32), events.rawBands[0].third)
        assertArrayEquals(pixels.copyOfRange(32, 48), events.rawBands[1].third)
    }

    @Test(timeout = 15_000)
    fun copyRectDanDesktopSize_danPermintaanPenuhSetelahResize() {
        val events = Events()
        fullSession(events = events, afterHandshake = { i, o ->
            i.expectUpdateRequest(false, 640, 480)
            o.write(bytes {
                writeByte(0); writeByte(0); writeShort(1)
                writeShort(5); writeShort(6); writeShort(100); writeShort(50); writeInt(1)
                writeShort(200); writeShort(300)
            }); o.flush()
            i.expectUpdateRequest(true, 640, 480)
            o.write(bytes {
                writeByte(0); writeByte(0); writeShort(1)
                writeShort(0); writeShort(0); writeShort(1024); writeShort(768); writeInt(-223)
            }); o.flush()
            i.expectUpdateRequest(false, 1024, 768) // setelah resize harus non-inkremental
        })
        assertEquals(
            listOf("start:1", "copy:5,6,100x50<-200,300", "end", "start:1", "size:1024x768", "end"),
            events.log,
        )
    }

    @Test(timeout = 15_000)
    fun bellDanClipboardServer_termasukPotongBatasDanLatin1() {
        val events = Events()
        fullSession(events = events, afterHandshake = { i, o ->
            i.expectUpdateRequest(false, 640, 480)
            o.writeByte(2) // Bell
            o.write(bytes { writeByte(3); write(ByteArray(3)); writeInt(4); write(bytesOf(0x63, 0xE9, 0x6C, 0x61)) }) // "céla" Latin-1
            o.flush()
        })
        assertEquals(listOf("bell", "cut:c\u00e9la"), events.log)
    }

    @Test(timeout = 15_000)
    fun clipboardPanjangNegatifDilewati() {
        val events = Events()
        fullSession(events = events, afterHandshake = { i, o ->
            i.expectUpdateRequest(false, 640, 480)
            o.write(bytes { writeByte(3); write(ByteArray(3)); writeInt(-6); write(ByteArray(6) { 7 }) })
            o.writeByte(2)
            o.flush()
        })
        assertEquals(listOf("bell"), events.log) // aliran tetap sinkron setelah melewati 6 byte
    }

    // ------------------------------------------------------------ pelanggaran protokol

    private fun assertLoopViolation(afterRequest: (DataOutputStream) -> Unit) {
        val events = Events()
        var caught: RfbException.ProtocolViolation? = null
        fullSession(events = events, afterHandshake = { i, o ->
            i.expectUpdateRequest(false, 640, 480)
            afterRequest(o); o.flush()
        }, clientBlock = { client ->
            client.handshake()
            try {
                client.runLoop()
                fail("seharusnya ProtocolViolation")
            } catch (e: RfbException.ProtocolViolation) {
                caught = e
            }
        })
        assertTrue(caught != null)
    }

    @Test(timeout = 15_000)
    fun encodingTidakDinegosiasikanDitolak() = assertLoopViolation {
        it.write(bytes { writeByte(0); writeByte(0); writeShort(1); writeShort(0); writeShort(0); writeShort(8); writeShort(8); writeInt(16) })
    }

    @Test(timeout = 15_000)
    fun persegiRawDiLuarDesktopDitolak() = assertLoopViolation {
        it.write(bytes { writeByte(0); writeByte(0); writeShort(1); writeShort(600); writeShort(0); writeShort(100); writeShort(10); writeInt(0) })
    }

    @Test(timeout = 15_000)
    fun copyRectSumberDiLuarDesktopDitolak() = assertLoopViolation {
        it.write(bytes {
            writeByte(0); writeByte(0); writeShort(1)
            writeShort(0); writeShort(0); writeShort(100); writeShort(100); writeInt(1)
            writeShort(600); writeShort(450)
        })
    }

    @Test(timeout = 15_000)
    fun tipePesanServerTidakDikenalDitolak() = assertLoopViolation { it.writeByte(77) }

    @Test(timeout = 15_000)
    fun setColourMapEntriesDitolakSebagaiTidakDidukung() {
        val events = Events()
        var caught: RfbException.Unsupported? = null
        fullSession(events = events, afterHandshake = { i, o ->
            i.expectUpdateRequest(false, 640, 480)
            o.writeByte(1); o.flush()
        }, clientBlock = { client ->
            client.handshake()
            try { client.runLoop() } catch (e: RfbException.Unsupported) { caught = e }
        })
        assertTrue(caught != null)
    }

    // ------------------------------------------------------------ pesan klien

    @Test(timeout = 15_000)
    fun pesanInputKlien_formatKawatPersis() {
        val events = Events()
        fullSession(
            config = RfbConfig(autoRequestUpdates = false),
            events = events,
            afterHandshake = { i, _ ->
                i.expectBytes(bytesOf(4, 1, 0, 0, 0, 0, 0xFF, 0xBE), "KeyEvent F1 down")
                i.expectBytes(bytesOf(4, 0, 0, 0, 0, 0, 0xFF, 0xBE), "KeyEvent F1 up")
                i.expectBytes(bytesOf(5, 1, 0x01, 0x90, 0x00, 0xC8), "PointerEvent kiri di 400,200")
                i.expectBytes(bytesOf(5, 0, 0x02, 0x7F, 0x01, 0xDF), "PointerEvent dijepit ke 639,479")
                i.expectBytes(bytesOf(5, 8, 0x00, 0x00, 0x00, 0x00), "PointerEvent roda atas, dijepit ke 0,0")
                i.expectBytes(bytesOf(6, 0, 0, 0, 0, 0, 0, 3, 0x61, 0x3F, 0xE9), "ClientCutText Latin-1")
                i.expectBytes(bytesOf(3, 1, 0, 1, 0, 2, 0, 10, 0, 20), "UpdateRequest inkremental area")
            },
            clientBlock = { client ->
                client.handshake()
                client.sendKeyEvent(true, 0xFFBE)
                client.sendKeyEvent(false, 0xFFBE)
                client.sendPointerEvent(1, 400, 200)
                client.sendPointerEvent(0, 5000, 5000)
                client.sendPointerEvent(8, -10, -10) // bit 3 = roda atas
                client.sendClientCutText("a\u20ACé") // euro tidak ada di Latin-1 -> '?'
                client.requestUpdate(true, 1, 2, 10, 20)
            },
        )
    }

    @Test(timeout = 15_000)
    fun close_menghentikanRunLoopTanpaPengecualian() {
        val events = Events()
        ScriptedServer { i, o ->
            o.writeAscii("RFB 003.008\n"); o.flush()
            i.expectBytes("RFB 003.008\n".toByteArray(), "versi")
            o.write(byteArrayOf(1, 1)); o.flush()
            i.expectBytes(bytesOf(1), "None")
            o.writeInt(0); o.flush()
            i.expectBytes(bytesOf(1), "ClientInit")
            o.serverInit(); o.flush()
            i.expectSetup()
            i.expectUpdateRequest(false, 640, 480)
            Thread.sleep(300) // server diam: klien akan memblokir di baca
        }.use { server ->
            val socket = TcpConnector.connect("127.0.0.1", server.port, 3_000)
            val client = RfbClient(socket.getInputStream(), socket.getOutputStream(), RfbConfig(), events)
            client.handshake()
            val failure = AtomicReference<Throwable>()
            val loop = Thread { try { client.runLoop() } catch (t: Throwable) { failure.set(t) } }
            loop.start()
            Thread.sleep(100)
            client.close()
            loop.join(3_000)
            assertFalse("runLoop harus berhenti setelah close()", loop.isAlive)
            assertNull("runLoop tidak boleh melempar setelah close(): ${failure.get()}", failure.get())
            server.awaitCompletion()
        }
    }
}
