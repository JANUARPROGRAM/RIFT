package com.rift.storage

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.rift.core.RiftError
import com.rift.core.RiftResult
import com.rift.testing.FakeSecretCipher
import com.rift.testing.TestDispatcherProvider
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class DataStoreProfileRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val cipher = FakeSecretCipher()
    private var now = 1_000L

    private fun TestScope.newRepo(): DataStoreProfileRepository {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            File(tmp.root, "profiles.preferences_pb")
        }
        return DataStoreProfileRepository(
            store,
            cipher,
            TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler)),
            clock = { now },
        )
    }

    private fun RiftResult<ConnectionProfile>.profile(): ConnectionProfile {
        assertTrue("seharusnya sukses: $this", this is RiftResult.Success)
        return (this as RiftResult.Success).value
    }

    @Test
    fun simpanBaru_terbacaDenganIdDanFlagPassword() = runTest {
        val repo = newRepo()
        val saved = repo.save(null, "Kantor", "192.168.1.5", 5901, PasswordChange.Replace("rahasia")).profile()

        assertTrue(saved.id.isNotEmpty())
        assertTrue(saved.hasPassword)
        assertEquals(listOf(saved), repo.observeProfiles().first())
        assertEquals(saved, repo.getProfile(saved.id))
    }

    @Test
    fun passwordTidakDisimpanSebagaiTeksBiasa() = runTest {
        val repo = newRepo()
        val saved = repo.save(null, "Kantor", "h", 5901, PasswordChange.Replace("rahasia")).profile()
        repo.getProfile(saved.id) // pastikan penulisan selesai

        val raw = File(tmp.root, "profiles.preferences_pb").readBytes().toString(Charsets.ISO_8859_1)
        assertFalse("password muncul sebagai teks biasa", raw.contains("rahasia"))
        assertTrue(raw.contains(FakeSecretCipher.PREFIX))
    }

    @Test
    fun readPassword_mengembalikanPasswordAsli() = runTest {
        val repo = newRepo()
        val saved = repo.save(null, "A", "h", 5900, PasswordChange.Replace("rahasia")).profile()
        assertEquals(RiftResult.Success("rahasia"), repo.readPassword(saved.id))
    }

    @Test
    fun keepMempertahankanClearMenghapus() = runTest {
        val repo = newRepo()
        val id = repo.save(null, "A", "h", 5900, PasswordChange.Replace("rahasia")).profile().id

        val kept = repo.save(id, "A2", "h2", 5902, PasswordChange.Keep).profile()
        assertTrue(kept.hasPassword)
        assertEquals("A2", kept.name)
        assertEquals(RiftResult.Success("rahasia"), repo.readPassword(id))

        val cleared = repo.save(id, "A2", "h2", 5902, PasswordChange.Clear).profile()
        assertFalse(cleared.hasPassword)
        assertEquals(RiftResult.Success(null), repo.readPassword(id))
        assertEquals(1, repo.observeProfiles().first().size)
    }

    @Test
    fun replaceDenganStringKosongSamaDenganClear() = runTest {
        val repo = newRepo()
        val id = repo.save(null, "A", "h", 5900, PasswordChange.Replace("rahasia")).profile().id
        assertFalse(repo.save(id, "A", "h", 5900, PasswordChange.Replace("")).profile().hasPassword)
    }

    @Test
    fun ubahProfilYangTidakAda_gagalNotFound() = runTest {
        val repo = newRepo()
        val result = repo.save("tidak-ada", "A", "h", 5900, PasswordChange.Keep)
        assertTrue(result is RiftResult.Failure && result.error is RiftError.NotFound)
        assertTrue(repo.observeProfiles().first().isEmpty())
    }

    @Test
    fun urutanTerbaruDiubahDiAtas() = runTest {
        val repo = newRepo()
        now = 1L
        val a = repo.save(null, "A", "h", 5900, PasswordChange.Keep).profile()
        now = 2L
        val b = repo.save(null, "B", "h", 5900, PasswordChange.Keep).profile()
        assertEquals(listOf(b.id, a.id), repo.observeProfiles().first().map { it.id })

        now = 3L
        repo.save(a.id, "A", "h", 5900, PasswordChange.Keep)
        assertEquals(listOf(a.id, b.id), repo.observeProfiles().first().map { it.id })
    }

    @Test
    fun hapus_menghilangkanProfil() = runTest {
        val repo = newRepo()
        val id = repo.save(null, "A", "h", 5900, PasswordChange.Replace("x")).profile().id
        assertEquals(RiftResult.Success(Unit), repo.delete(id))
        assertTrue(repo.observeProfiles().first().isEmpty())
        assertEquals(null, repo.getProfile(id))
    }

    @Test
    fun enkripsiGagal_simpanGagalDanTidakAdaDataTertulis() = runTest {
        val repo = newRepo()
        cipher.failEncrypt = true
        val result = repo.save(null, "A", "h", 5900, PasswordChange.Replace("x"))
        assertTrue(result is RiftResult.Failure && result.error is RiftError.Unknown)
        assertTrue(repo.observeProfiles().first().isEmpty())
    }

    @Test
    fun dekripsiGagal_readPasswordGagalTanpaCrash() = runTest {
        val repo = newRepo()
        val id = repo.save(null, "A", "h", 5900, PasswordChange.Replace("x")).profile().id
        cipher.failDecrypt = true
        val result = repo.readPassword(id)
        assertTrue(result is RiftResult.Failure)
        assertNotEquals(RiftResult.Success("x"), result)
    }
}
