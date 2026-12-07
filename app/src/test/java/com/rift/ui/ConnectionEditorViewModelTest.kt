package com.rift.ui

import com.rift.core.RiftError
import com.rift.storage.ConnectionProfile
import com.rift.storage.HostError
import com.rift.storage.PasswordChange
import com.rift.testing.FakeProfileRepository
import com.rift.testing.MainDispatcherRule
import com.rift.ui.editor.ConnectionEditorViewModel
import com.rift.ui.editor.EditorEvent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ConnectionEditorViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val repo = FakeProfileRepository()
    private val existing = ConnectionProfile("p1", "Rumah", "10.0.0.2", 5902, hasPassword = true, updatedAt = 1)

    @Test
    fun profilBaru_memuatNilaiAwalDefault() {
        val vm = ConnectionEditorViewModel(repo, null)
        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertFalse(state.isEditing)
        assertEquals("5901", state.initial?.port)
    }

    @Test
    fun ubahProfil_memuatDataTersimpan() {
        repo.seed(existing, password = "pw")
        val vm = ConnectionEditorViewModel(repo, "p1")
        val state = vm.uiState.value
        assertTrue(state.isEditing)
        assertEquals("Rumah", state.initial?.name)
        assertEquals("5902", state.initial?.port)
        assertTrue(state.hasStoredPassword)
    }

    @Test
    fun profilTidakAda_loadFailed() {
        val vm = ConnectionEditorViewModel(repo, "tidak-ada")
        assertTrue(vm.uiState.value.loadFailed)
        assertNull(vm.uiState.value.initial)
    }

    @Test
    fun onInitialApplied_menghapusNilaiAwal() {
        val vm = ConnectionEditorViewModel(repo, null)
        vm.onInitialApplied()
        assertNull(vm.uiState.value.initial)
    }

    @Test
    fun masukanTidakValid_menampilkanKesalahanDanTidakMenyimpan() {
        val vm = ConnectionEditorViewModel(repo, null)
        vm.save("Kantor", "host salah", "5901", "", false)
        assertEquals(HostError.INVALID, vm.uiState.value.errors.host)
        assertEquals(0, repo.saveCalls)
        assertFalse(vm.uiState.value.isSaving)
    }

    @Test
    fun masukanValid_menyimpanDanMengirimEventSaved() = runTest {
        val vm = ConnectionEditorViewModel(repo, null)
        vm.save(" Kantor ", "192.168.1.10", "5901", "rahasia", false)

        assertEquals(EditorEvent.Saved, vm.events.first())
        assertEquals(1, repo.saveCalls)
        assertEquals(PasswordChange.Replace("rahasia"), repo.lastPasswordChange)
        val saved = repo.observeProfiles().first().single()
        assertEquals("Kantor", saved.name)
        assertFalse(vm.uiState.value.isSaving)
    }

    @Test
    fun passwordKosong_mempertahankan_kecualiDiminta_hapus() = runTest {
        repo.seed(existing, password = "pw")
        val vm = ConnectionEditorViewModel(repo, "p1")

        vm.save("Rumah", "10.0.0.2", "5902", "", false)
        assertEquals(PasswordChange.Keep, repo.lastPasswordChange)

        vm.save("Rumah", "10.0.0.2", "5902", "", true)
        assertEquals(PasswordChange.Clear, repo.lastPasswordChange)
    }

    @Test
    fun simpanGagal_mengirimEventSaveFailed() = runTest {
        repo.saveError = RiftError.Unknown("gagal", IllegalStateException())
        val vm = ConnectionEditorViewModel(repo, null)
        vm.save("Kantor", "192.168.1.10", "5901", "", false)

        val event = vm.events.first()
        assertTrue(event is EditorEvent.SaveFailed)
        assertFalse(vm.uiState.value.isSaving)
    }
}
