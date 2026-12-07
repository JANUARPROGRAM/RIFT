package com.rift.ui.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.rift.core.AppContainer
import com.rift.core.RiftError
import com.rift.core.RiftResult
import com.rift.storage.ConnectionValidator
import com.rift.storage.PasswordChange
import com.rift.storage.ProfileRepository
import com.rift.storage.ValidationErrors
import com.rift.storage.ValidationOutcome
import java.io.IOException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

/** Nilai awal formulir; non-null hanya sampai diterapkan ke view (lihat [ConnectionEditorViewModel.onInitialApplied]). */
data class EditorInitialValues(val name: String, val host: String, val port: String)

data class EditorUiState(
    val isLoading: Boolean = true,
    val loadFailed: Boolean = false,
    val isEditing: Boolean = false,
    val initial: EditorInitialValues? = null,
    val hasStoredPassword: Boolean = false,
    val errors: ValidationErrors = ValidationErrors.NONE,
    val isSaving: Boolean = false,
)

sealed interface EditorEvent {
    data object Saved : EditorEvent
    data class SaveFailed(val error: RiftError) : EditorEvent
}

class ConnectionEditorViewModel(
    private val repository: ProfileRepository,
    private val profileId: String?,
) : ViewModel() {

    private val _uiState = MutableStateFlow(EditorUiState(isEditing = profileId != null))
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private val _events = Channel<EditorEvent>(Channel.BUFFERED)
    val events: Flow<EditorEvent> = _events.receiveAsFlow()

    init {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            if (profileId == null) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        initial = EditorInitialValues("", "", ConnectionValidator.DEFAULT_PORT.toString()),
                    )
                }
                return@launch
            }
            val profile = try {
                repository.getProfile(profileId)
            } catch (e: IOException) {
                null
            } catch (e: SerializationException) {
                null
            }
            _uiState.update {
                if (profile == null) {
                    it.copy(isLoading = false, loadFailed = true)
                } else {
                    it.copy(
                        isLoading = false,
                        initial = EditorInitialValues(profile.name, profile.host, profile.port.toString()),
                        hasStoredPassword = profile.hasPassword,
                    )
                }
            }
        }
    }

    /** Dipanggil view setelah nilai awal diisikan, agar tidak menimpa ketikan saat rotasi layar. */
    fun onInitialApplied() {
        _uiState.update { it.copy(initial = null) }
    }

    fun save(name: String, host: String, portText: String, password: String, clearPassword: Boolean) {
        if (_uiState.value.isSaving) return
        val input = when (val outcome = ConnectionValidator.validate(name, host, portText)) {
            is ValidationOutcome.Invalid -> {
                _uiState.update { it.copy(errors = outcome.errors) }
                return
            }
            is ValidationOutcome.Valid -> outcome.input
        }
        _uiState.update { it.copy(errors = ValidationErrors.NONE, isSaving = true) }

        val change = when {
            password.isNotEmpty() -> PasswordChange.Replace(password)
            clearPassword -> PasswordChange.Clear
            else -> PasswordChange.Keep
        }
        viewModelScope.launch {
            val result = repository.save(profileId, input.name, input.host, input.port, change)
            _uiState.update { it.copy(isSaving = false) }
            when (result) {
                is RiftResult.Success -> _events.send(EditorEvent.Saved)
                is RiftResult.Failure -> _events.send(EditorEvent.SaveFailed(result.error))
            }
        }
    }

    companion object {
        fun factory(container: AppContainer, profileId: String?) = viewModelFactory {
            initializer { ConnectionEditorViewModel(container.profileRepository, profileId) }
        }
    }
}
