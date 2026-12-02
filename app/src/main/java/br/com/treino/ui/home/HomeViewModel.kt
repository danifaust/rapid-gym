package br.com.treino.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.domain.repository.*
import br.com.treino.domain.usecase.selectNextWorkout
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext
import java.time.Instant

data class HomeUiState(
    val programs: List<Program> = emptyList(), val selected: Program? = null, val next: WorkoutTemplate? = null,
    val sessions: List<WorkoutSession> = emptyList(), val active: WorkoutSession? = null,
    val busy: Boolean = false, val error: Int? = null, val openSessionId: UUID? = null,
    val loading: Boolean = true,
    val exerciseNames: Map<UUID, String> = emptyMap(),
    val now: Instant = Instant.now(),
)

class HomeViewModel(programs: ProgramRepository, private val sessions: SessionRepository, exercises: ExerciseRepository? = null) : ViewModel() {
    private val selectedId = MutableStateFlow<UUID?>(null)
    private val local = MutableStateFlow(HomeUiState())
    private val names = exercises?.observeExercises()?.map { rows -> rows.associate { it.id to it.displayName } } ?: flowOf(emptyMap())
    private val ticker = flow { while (kotlinx.coroutines.currentCoroutineContext().isActive) { emit(Instant.now()); delay(1000) } }
    private val base = combine(programs.observePrograms(), sessions.observeSessions(), selectedId, local) { list, history, id, status ->
        val selected = list.firstOrNull { it.id == id } ?: list.firstOrNull()
        status.copy(programs = list, selected = selected, sessions = history, loading = false,
            next = selected?.let { selectNextWorkout(it.workouts, history) }, active = history.firstOrNull { it.finishedAt == null })
    }
    val state = combine(base, names, ticker) { state, names, now -> state.copy(exerciseNames = names, now = now) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun select(id: UUID) { selectedId.value = id }
    fun opened() { local.update { it.copy(openSessionId = null) } }
    fun resume(id: UUID) { local.update { it.copy(openSessionId = id, error = null) } }
    fun start(workoutId: UUID) {
        if (local.value.busy) return
        local.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val id = sessions.startSession(workoutId)
                local.update { it.copy(busy = false, openSessionId = id) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                local.update { it.copy(busy = false, error = if (error is IllegalStateException) R.string.workout_already_active else R.string.workout_start_error) }
            }
        }
    }
}
