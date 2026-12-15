package br.com.treino.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import br.com.treino.AppContainer
import br.com.treino.domain.model.*
import java.io.IOException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

data class AppUiState(
    val programs: List<Program> = emptyList(),
    val exercises: List<Exercise> = emptyList(),
    val sessions: List<WorkoutSession> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val loading: Boolean = true,
)

class AppViewModel(private val container: AppContainer) : ViewModel() {
    private val initialized = MutableStateFlow(false)
    private val _catalogError = MutableStateFlow(false)
    val catalogError = _catalogError.asStateFlow()
    val state = combine(container.programs.observePrograms(), container.exercises.observeExercises(),
        container.sessions.observeSessions(), container.settings.settings, initialized) { programs, exercises, sessions, settings, ready ->
        AppUiState(programs, exercises, sessions, settings, loading = !ready)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppUiState())

    private val _settingsError = MutableStateFlow(false)
    val settingsError = _settingsError.asStateFlow()

    init {
        viewModelScope.launch { container.workoutIdle.observe() }
        viewModelScope.launch {
            try { container.maintenance.recoverSettings() }
            catch (error: Exception) {
                if (error is CancellationException) throw error
                _settingsError.value = true
            }
            ensureCatalog()
            initialized.value = true
            container.restTimer.observe()
        }
    }

    /** Re-add newly bundled exercises after restoring an older catalog, keeping restored edits. */
    fun refreshCatalog() { viewModelScope.launch { ensureCatalog() } }
    private suspend fun ensureCatalog() {
        try {
            container.exercises.ensureBuiltIns(builtInExercises())
            _catalogError.value = false
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            _catalogError.value = true
        }
    }

    fun setRestTimer(enabled: Boolean) = saveSetting { container.settings.setRestTimerEnabled(enabled) }
    fun setVibration(enabled: Boolean) = saveSetting { container.settings.setVibrationEnabled(enabled) }
    fun setSound(enabled: Boolean) = saveSetting { container.settings.setTimerSoundEnabled(enabled) }
    fun setWeightUnit(unit: WeightUnit) = saveSetting { container.settings.setWeightUnit(unit) }
    fun setTheme(theme: AppTheme) = saveSetting { container.settings.setTheme(theme) }

    private fun saveSetting(write: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                write()
                _settingsError.value = false
            } catch (_: IOException) {
                _settingsError.value = true
            }
        }
    }

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(AppViewModel::class.java))
                @Suppress("UNCHECKED_CAST")
                return AppViewModel(container) as T
            }
        }
    }
}
