package com.rift.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.rift.core.DispatcherProvider
import com.rift.core.RiftError
import com.rift.core.RiftResult
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** DataStore global untuk profil koneksi. */
val Context.profileDataStore: DataStore<Preferences> by preferencesDataStore(name = "rift_profiles")

/** Bentuk tersimpan. Password hanya ada sebagai [passwordCipher] (token terenkripsi). */
@Serializable
private data class StoredProfile(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val passwordCipher: String? = null,
    val updatedAt: Long,
)

/**
 * Profil disimpan sebagai satu daftar JSON di Preferences DataStore. Jumlah profil kecil
 * (puluhan), jadi satu entri atomik lebih sederhana daripada tabel; Room tidak diperlukan.
 */
class DataStoreProfileRepository(
    private val dataStore: DataStore<Preferences>,
    private val cipher: SecretCipher,
    private val dispatchers: DispatcherProvider,
    private val clock: () -> Long = System::currentTimeMillis,
) : ProfileRepository {

    private val json = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(StoredProfile.serializer())

    private fun decode(prefs: Preferences): List<StoredProfile> =
        prefs[KEY_PROFILES]?.let { json.decodeFromString(listSerializer, it) } ?: emptyList()

    private fun StoredProfile.toDomain() =
        ConnectionProfile(id, name, host, port, hasPassword = passwordCipher != null, updatedAt = updatedAt)

    override fun observeProfiles(): Flow<List<ConnectionProfile>> =
        dataStore.data.map { prefs ->
            decode(prefs).sortedByDescending { it.updatedAt }.map { it.toDomain() }
        }

    override suspend fun getProfile(id: String): ConnectionProfile? =
        decode(dataStore.data.first()).firstOrNull { it.id == id }?.toDomain()

    override suspend fun readPassword(id: String): RiftResult<String?> = withContext(dispatchers.io) {
        try {
            val stored = decode(dataStore.data.first()).firstOrNull { it.id == id }
                ?: return@withContext RiftResult.Failure(RiftError.NotFound("Profil tidak ditemukan"))
            RiftResult.Success(stored.passwordCipher?.let(cipher::decrypt))
        } catch (e: IOException) {
            failure("Gagal membaca penyimpanan profil", e)
        } catch (e: SerializationException) {
            failure("Data profil rusak", e)
        } catch (e: GeneralSecurityException) {
            failure("Password tersimpan tidak dapat didekripsi", e)
        } catch (e: ProviderException) {
            failure("Keystore tidak tersedia", e)
        } catch (e: IllegalArgumentException) {
            failure("Password tersimpan rusak", e)
        }
    }

    override suspend fun save(
        id: String?,
        name: String,
        host: String,
        port: Int,
        password: PasswordChange,
    ): RiftResult<ConnectionProfile> = withContext(dispatchers.io) {
        try {
            var saved: StoredProfile? = null
            var missing = false
            dataStore.edit { prefs ->
                val current = decode(prefs)
                val existing = id?.let { key -> current.firstOrNull { it.id == key } }
                if (id != null && existing == null) {
                    missing = true
                    return@edit
                }
                val passwordCipher = when (password) {
                    PasswordChange.Keep -> existing?.passwordCipher
                    PasswordChange.Clear -> null
                    is PasswordChange.Replace ->
                        password.value.takeIf { it.isNotEmpty() }?.let(cipher::encrypt)
                }
                val updated = StoredProfile(
                    id = id ?: UUID.randomUUID().toString(),
                    name = name,
                    host = host,
                    port = port,
                    passwordCipher = passwordCipher,
                    updatedAt = clock(),
                )
                saved = updated
                prefs[KEY_PROFILES] =
                    json.encodeToString(listSerializer, current.filterNot { it.id == updated.id } + updated)
            }
            val result = saved
            when {
                missing -> RiftResult.Failure(RiftError.NotFound("Profil tidak ditemukan"))
                result == null -> RiftResult.Failure(RiftError.Unknown("Profil tidak tersimpan", IllegalStateException()))
                else -> RiftResult.Success(result.toDomain())
            }
        } catch (e: IOException) {
            failure("Gagal menulis penyimpanan profil", e)
        } catch (e: SerializationException) {
            failure("Data profil rusak", e)
        } catch (e: GeneralSecurityException) {
            failure("Password tidak dapat dienkripsi", e)
        } catch (e: ProviderException) {
            failure("Keystore tidak tersedia", e)
        }
    }

    override suspend fun delete(id: String): RiftResult<Unit> = withContext(dispatchers.io) {
        try {
            dataStore.edit { prefs ->
                val remaining = decode(prefs).filterNot { it.id == id }
                prefs[KEY_PROFILES] = json.encodeToString(listSerializer, remaining)
            }
            RiftResult.Success(Unit)
        } catch (e: IOException) {
            failure("Gagal menulis penyimpanan profil", e)
        } catch (e: SerializationException) {
            failure("Data profil rusak", e)
        }
    }

    private fun failure(message: String, cause: Throwable) =
        RiftResult.Failure(RiftError.Unknown(message, cause))

    private companion object {
        val KEY_PROFILES = stringPreferencesKey("profiles_json")
    }
}
