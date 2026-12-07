package com.rift.ui.saved

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.rift.core.AppContainer
import com.rift.core.RiftResult
import com.rift.storage.ConnectionProfile
import com.rift.storage.ProfileRepository
import java.io.IOException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

sealed interface SavedUiState {
    data object Loading : SavedUiState
    data object Empty : SavedUiState
    data class Success(val profiles: List<ConnectionProfile>) : SavedUiState
    data object Error : SavedUiState
}

sealed interface SavedEvent {
    data object DeleteFailed : SavedEvent
}

class SavedConnectionsViewModel(private val repository: ProfileRepository) : ViewModel() {

    val uiState: StateFlow<SavedUiState> = repository.observeProfiles()
        .map<List<ConnectionProfile>, SavedUiState> {
            if (it.isEmpty()) SavedUiState.Empty else SavedUiState.Success(it)
        }
        .catch { e ->
            if (e is IOException || e is SerializationException) emit(SavedUiState.Error) else throw e
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SavedUiState.Loading)

    private val _events = Channel<SavedEvent>(Channel.BUFFERED)
    val events: Flow<SavedEvent> = _events.receiveAsFlow()

    fun delete(id: String) {
        viewModelScope.launch {
            if (repository.delete(id) is RiftResult.Failure) _events.send(SavedEvent.DeleteFailed)
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(container: AppContainer) = viewModelFactory {
            initializer { SavedConnectionsViewModel(container.profileRepository) }
        }
    }
}
