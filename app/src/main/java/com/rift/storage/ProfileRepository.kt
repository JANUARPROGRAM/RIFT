package com.rift.storage

import com.rift.core.RiftResult
import kotlinx.coroutines.flow.Flow

/** Kontrak penyimpanan profil koneksi. UI dan ViewModel hanya mengenal antarmuka ini. */
interface ProfileRepository {

    /**
     * Seluruh profil, yang terbaru diubah lebih dulu. Flow gagal dengan
     * [java.io.IOException] atau [kotlinx.serialization.SerializationException]
     * bila data tidak dapat dibaca; pemanggil wajib menanganinya.
     */
    fun observeProfiles(): Flow<List<ConnectionProfile>>

    /** Profil dengan [id], atau null bila tidak ada. */
    suspend fun getProfile(id: String): ConnectionProfile?

    /** Password tersimpan (didekripsi) untuk [id]; `Success(null)` bila tidak ada password. */
    suspend fun readPassword(id: String): RiftResult<String?>

    /** Membuat profil baru ([id] null) atau memperbarui profil yang ada. */
    suspend fun save(
        id: String?,
        name: String,
        host: String,
        port: Int,
        password: PasswordChange,
    ): RiftResult<ConnectionProfile>

    suspend fun delete(id: String): RiftResult<Unit>
}
