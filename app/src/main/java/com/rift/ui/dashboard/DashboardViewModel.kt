package com.rift.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.rift.core.AppContainer
import com.rift.storage.ConnectionProfile
import com.rift.storage.ProfileRepository
import java.io.IOException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.SerializationException

sealed interface DashboardUiState {
    data object Loading : DashboardUiState
    data class Ready(val profileCount: Int) : DashboardUiState
    data object Error : DashboardUiState
}

class DashboardViewModel(repository: ProfileRepository) : ViewModel() {

    val uiState: StateFlow<DashboardUiState> = repository.observeProfiles()
        .map<List<ConnectionProfile>, DashboardUiState> { DashboardUiState.Ready(it.size) }
        .catch { e ->
            if (e is IOException || e is SerializationException) emit(DashboardUiState.Error) else throw e
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DashboardUiState.Loading)

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(container: AppContainer) = viewModelFactory {
            initializer { DashboardViewModel(container.profileRepository) }
        }
    }
}
