package com.rift.storage

import java.security.GeneralSecurityException

/** Enkripsi rahasia kecil (password) menjadi token teks yang aman disimpan. */
interface SecretCipher {
    /** @throws GeneralSecurityException bila enkripsi gagal. */
    fun encrypt(plainText: String): String

    /**
     * @throws GeneralSecurityException bila token rusak, kunci hilang, atau autentikasi GCM gagal.
     * @throws IllegalArgumentException bila token bukan Base64 yang valid.
     */
    fun decrypt(token: String): String
}
