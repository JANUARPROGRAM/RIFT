package com.rift.protocol

import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * VNC Authentication (RFC 6143 bagian 7.2.2): server mengirim tantangan 16 byte, klien
 * menjawab dengan DES-ECB atas tantangan itu. Kunci DES adalah password (maksimal 8 byte,
 * sisa diisi nol) dengan urutan bit tiap byte dibalik, kekhasan implementasi VNC asli.
 *
 * Catatan keamanan: DES dengan kunci 8 karakter lemah dan lalu lintas tidak dienkripsi.
 * Gunakan SSH tunnel atau VPN pada jaringan yang tidak tepercaya.
 */
object VncAuth {
    const val CHALLENGE_SIZE = 16
    private const val KEY_SIZE = 8

    fun response(challenge: ByteArray, password: String): ByteArray {
        require(challenge.size == CHALLENGE_SIZE) { "Tantangan VNC harus $CHALLENGE_SIZE byte" }
        val cipher = Cipher.getInstance("DES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(vncKey(password), "DES"))
        return cipher.doFinal(challenge)
    }

    /** Password dikodekan ISO-8859-1 (karakter di luar rentang menjadi '?'), dipotong 8 byte. */
    internal fun vncKey(password: String): ByteArray {
        val bytes = password.toByteArray(Charsets.ISO_8859_1)
        return ByteArray(KEY_SIZE) { i -> if (i < bytes.size) reverseBits(bytes[i]) else 0 }
    }

    internal fun reverseBits(value: Byte): Byte {
        var v = value.toInt() and 0xFF
        var r = 0
        repeat(8) {
            r = (r shl 1) or (v and 1)
            v = v shr 1
        }
        return r.toByte()
    }
}
