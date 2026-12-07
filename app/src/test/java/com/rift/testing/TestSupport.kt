package com.rift.testing

import com.rift.core.DispatcherProvider
import com.rift.core.RiftError
import com.rift.core.RiftResult
import com.rift.storage.ConnectionProfile
import com.rift.storage.PasswordChange
import com.rift.storage.ProfileRepository
import com.rift.storage.SecretCipher
import java.security.GeneralSecurityException
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** Mengganti Dispatchers.Main agar ViewModel dapat dites di JVM. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    private val dispatcher: TestDispatcher = UnconfinedTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

class TestDispatcherProvider(dispatcher: CoroutineDispatcher) : DispatcherProvider {
    override val main = dispatcher
    override val io = dispatcher
    override val default = dispatcher
}

/** Cipher uji yang dapat dibalik. Token memakai awalan agar teks asli jelas tidak tersimpan apa adanya. */
class FakeSecretCipher : SecretCipher {
    var failEncrypt = false
    var failDecrypt = false

    override fun encrypt(plainText: String): String {
        if (failEncrypt) throw GeneralSecurityException("enkripsi gagal (uji)")
        return PREFIX + plainText.reversed()
    }

    override fun decrypt(token: String): String {
        if (failDecrypt || !token.startsWith(PREFIX)) throw GeneralSecurityException("dekripsi gagal (uji)")
        return token.removePrefix(PREFIX).reversed()
    }

    companion object {
        const val PREFIX = "enc:"
    }
}

/** Repositori dalam memori untuk tes ViewModel. */
class FakeProfileRepository : ProfileRepository {
    private val profiles = MutableStateFlow<List<ConnectionProfile>>(emptyList())
    private val passwords = mutableMapOf<String, String>()

    var saveError: RiftError? = null
    var saveCalls = 0
        private set
    var lastPasswordChange: PasswordChange? = null
        private set

    fun seed(profile: ConnectionProfile, password: String? = null) {
        profiles.value = profiles.value.filterNot { it.id == profile.id } + profile
        if (password != null) passwords[profile.id] = password
    }

    override fun observeProfiles(): Flow<List<ConnectionProfile>> =
        profiles.map { list -> list.sortedByDescending { it.updatedAt } }

    override suspend fun getProfile(id: String) = profiles.value.firstOrNull { it.id == id }

    override suspend fun readPassword(id: String): RiftResult<String?> = RiftResult.Success(passwords[id])

    override suspend fun save(
        id: String?,
        name: String,
        host: String,
        port: Int,
        password: PasswordChange,
    ): RiftResult<ConnectionProfile> {
        saveCalls++
        lastPasswordChange = password
        saveError?.let { return RiftResult.Failure(it) }
        val key = id ?: UUID.randomUUID().toString()
        if (id != null && getProfile(id) == null) {
            return RiftResult.Failure(RiftError.NotFound("tidak ada"))
        }
        when (password) {
            PasswordChange.Keep -> Unit
            PasswordChange.Clear -> passwords.remove(key)
            is PasswordChange.Replace -> passwords[key] = password.value
        }
        val profile = ConnectionProfile(key, name, host, port, passwords.containsKey(key), updatedAt = saveCalls.toLong())
        seed(profile)
        return RiftResult.Success(profile)
    }

    override suspend fun delete(id: String): RiftResult<Unit> {
        profiles.value = profiles.value.filterNot { it.id == id }
        passwords.remove(id)
        return RiftResult.Success(Unit)
    }
}
