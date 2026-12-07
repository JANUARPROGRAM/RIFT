package com.rift.storage

/**
 * Profil koneksi ke satu server VNC. Password tidak pernah menjadi bagian dari model
 * ini; hanya [hasPassword] yang terlihat oleh UI. Password dibaca terpisah saat
 * koneksi dibuat ([ProfileRepository.readPassword]).
 */
data class ConnectionProfile(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val hasPassword: Boolean,
    val updatedAt: Long,
)

/** Perubahan password saat menyimpan profil. */
sealed interface PasswordChange {
    /** Pertahankan password yang sudah tersimpan (profil baru: tanpa password). */
    data object Keep : PasswordChange

    /** Hapus password tersimpan. */
    data object Clear : PasswordChange

    /** Ganti dengan password baru; string kosong diperlakukan sebagai [Clear]. */
    data class Replace(val value: String) : PasswordChange
}
