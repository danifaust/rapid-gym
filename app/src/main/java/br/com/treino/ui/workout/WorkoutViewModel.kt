package br.com.treino.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.treino.R
import br.com.treino.data.timer.ExerciseCountdown
import br.com.treino.data.timer.TimedExerciseTimer
import br.com.treino.domain.model.*
import br.com.treino.domain.repository.*
import br.com.treino.domain.usecase.*
import java.time.Clock
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class WorkoutFieldKey(val setId: UUID, val field: WorkoutField)
data class WorkoutUndoNotice(val token: UUID, val message: Int)

data class WorkoutUiState(
    val session: WorkoutSession? = null,
    val settings: AppSettings = AppSettings(),
    val previous: Map<UUID, ExerciseSession?> = emptyMap(),
    val drafts: Map<WorkoutFieldKey, String> = emptyMap(),
    val invalid: Set<WorkoutFieldKey> = emptySet(),
    val focused: WorkoutFieldKey? = null,
    val focusRequest: WorkoutFieldKey? = null,
    val now: Instant = Instant.now(),
    val loading: Boolean = true,
    val pendingWrites: Int = 0,
    val error: Int? = null,
    val finishSheet: Boolean = false,
    val finishing: Boolean = false,
    val discarded: Boolean = false,
    val undo: WorkoutUndoNotice? = null,
    val adjustmentSteps: Map<String, Double> = emptyMap(),
    val addedExerciseId: UUID? = null,
    val orderSavedToken: UUID? = null,
    val achievements: Map<UUID, SetAchievement> = emptyMap(),
    val exerciseCountdown: ExerciseCountdown? = null,
    val exerciseTimerAvailable: Boolean = false,
    val exerciseTimerAutomaticRest: Boolean? = null,
)

class WorkoutViewModel(
    private val id: UUID,
    private val sessions: SessionRepository,
    settings: SettingsRepository,
    private val timer: RestTimer,
    private val writes: WorkoutCommandQueue,
    private val clock: Clock = Clock.systemUTC(),
    private val exerciseTimer: TimedExerciseTimer? = null,
    private val onWorkoutSaved: () -> Unit = {},
    private val onWorkoutInteraction: () -> Unit = {},
) : ViewModel() {
    private val _state = MutableStateFlow(WorkoutUiState(now = clock.instant(), exerciseTimerAvailable = exerciseTimer != null,
        exerciseTimerAutomaticRest = exerciseTimer?.automaticRest?.value))
    val state = _state.asStateFlow()
    private val requestedPrevious = mutableMapOf<UUID, UUID>()
    private val visible = MutableStateFlow(false)
    private var visibleSince = clock.instant()
    fun setVisible(value: Boolean) {
        if (value && !visible.value) visibleSince = clock.instant()
        if (value && !visible.value) viewModelScope.launch {
            try { exerciseTimer?.resume(id) } catch (error: Exception) { failure(error, R.string.exercise_timer_error) }
        }
        visible.value = value
    }

    init {
        viewModelScope.launch {
            exerciseTimer?.automaticRest?.collect { value -> _state.update { it.copy(exerciseTimerAutomaticRest = value) } }
        }
        viewModelScope.launch {
            exerciseTimer?.countdown?.collect { value ->
                _state.update { it.copy(exerciseCountdown = value?.takeIf { countdown -> countdown.sessionId == id }) }
            }
        }
        viewModelScope.launch {
            try { sessions.observeSession(id).collect { session ->
                val ids = session?.exercises?.flatMap { it.sets }?.map { it.id }?.toSet().orEmpty()
                val exerciseIds = session?.exercises?.map { it.id }?.toSet().orEmpty()
                requestedPrevious.keys.retainAll(exerciseIds)
                _state.update { it.copy(session = session, loading = false, error = if (session == null && !it.finishing && !it.discarded) R.string.workout_not_found else it.error,
                    drafts = it.drafts.filterKeys { key -> key.setId in ids }, invalid = it.invalid.filter { key -> key.setId in ids }.toSet(),
                    focused = it.focused?.takeIf { key -> key.setId in ids }, focusRequest = it.focusRequest?.takeIf { key -> key.setId in ids },
                    previous = it.previous.filterKeys { key -> key in exerciseIds }) }
                timer.sync(session)
                exerciseTimer?.reconcile(session)
                session?.exercises?.forEach { exercise ->
                    val sourceId = exercise.exerciseId
                    if (sourceId != null && requestedPrevious[exercise.id] != sourceId) {
                        requestedPrevious[exercise.id] = sourceId
                        _state.update { it.copy(previous = it.previous - exercise.id) }
                        viewModelScope.launch {
                        try {
                            val previous = sessions.getPreviousExercise(sourceId, id)
                            if (requestedPrevious[exercise.id] == sourceId) _state.update { it.copy(previous = it.previous + (exercise.id to previous)) }
                        } catch (error: Exception) { failure(error, R.string.workout_read_error) }
                        }
                    }
                }
            } } catch (error: Exception) { failure(error, R.string.workout_read_error) }
        }
        viewModelScope.launch {
            val baseline=combine(
                sessions.observeSessions().map { all -> all.filter { it.finishedAt != null } }.distinctUntilChanged(),
                state.map { it.session?.startedAt }.distinctUntilChanged()) { all, started ->
                ExerciseRecordBaseline.from(all,started ?: Instant.MIN)
            }
            combine(baseline,state.map { it.session }.distinctUntilChanged()) { history, active ->
                active?.let(history::achievements).orEmpty()
            }.collect { records -> _state.update { it.copy(achievements = records) } }
        }
        viewModelScope.launch { sessions.observeAdjustmentSteps().collect { steps -> _state.update { it.copy(adjustmentSteps = steps) } } }
        viewModelScope.launch {
            settings.settings.collect { preferences -> _state.update {
                it.copy(settings = preferences, drafts = if (it.settings.weightUnit == preferences.weightUnit) it.drafts else emptyMap())
            } }
        }
        viewModelScope.launch {
            while (isActive) {
                visible.first { it }
                val now = clock.instant()
                _state.update { it.copy(now = now) }
                val exercise = _state.value.exerciseCountdown
                if (exercise != null && !exercise.reached && exercise.deadline <= now) {
                    try { exerciseTimer?.resume(id) } catch (error: Exception) { failure(error, R.string.exercise_timer_error) }
                }
                val deadline = _state.value.session?.takeIf { it.finishedAt == null }?.restEndsAt
                if (deadline != null && deadline <= now) {
                    try {
                        if (deadline < visibleSince) sessions.consumeRest(id, deadline)
                        else timer.expire(id, deadline)
                    } catch (error: Exception) { failure(error, R.string.rest_timer_error) }
                }
                delay(250)
            }
        }
    }

    fun focus(key: WorkoutFieldKey) { _state.update { it.copy(focused = key, focusRequest = null) } }
    fun requestFocus(key: WorkoutFieldKey) { _state.update { it.copy(focused = key, focusRequest = key) } }
    fun clearFocus() { _state.update { it.copy(focused = null, focusRequest = null) } }
    fun edit(key: WorkoutFieldKey, raw: String) {
        if (_state.value.finishing) return
        onWorkoutInteraction()
        val set = _state.value.session?.exercises?.flatMap { it.sets }?.firstOrNull { it.id == key.setId } ?: return
        val parsed = runCatching {
            parseWorkoutEdit(key.field, raw, _state.value.settings.weightUnit).also { edit ->
                if (set?.status == SetStatus.COMPLETED) when (edit) {
                    is SetValueEdit.Repetitions -> require((edit.count ?: 0) > 0)
                    is SetValueEdit.Duration -> require((edit.seconds ?: 0) > 0)
                    else -> Unit
                }
            }
        }
        val updated = _state.updateAndGet { current ->
            if (current.session?.exercises?.none { e -> e.sets.any { it.id == key.setId } } != false) current
            else current.copy(drafts = current.drafts + (key to raw),
                invalid = if (parsed.isSuccess) current.invalid - key else current.invalid + key, error = null)
        }
        if (updated.drafts[key] == raw) parsed.getOrNull()?.let { value -> command { sessions.editSet(key.setId, value) } }
    }

    fun adjust(key: WorkoutFieldKey, delta: Int) = adjustAmount(key, delta.toDouble())
    fun adjustAmount(key: WorkoutFieldKey, delta: Double) {
        val current = _state.value
        val set = current.session?.exercises?.flatMap { it.sets }?.firstOrNull { it.id == key.setId } ?: return
        val raw = current.drafts[key] ?: setFieldText(set, key.field, current.settings.weightUnit)
        if (key in current.invalid) return
        val next = if (key.field == WorkoutField.WEIGHT) {
            val value = raw.replace(',', '.').toDoubleOrNull() ?: 0.0
            formatWorkoutNumber((value + delta).coerceAtLeast(0.0))
        } else {
            val value = raw.toLongOrNull() ?: 0
            (value + delta.toLong()).coerceIn(0, Int.MAX_VALUE.toLong()).toString()
        }
        edit(key, next)
    }

    fun complete(setId: UUID): Boolean {
        val current = _state.value
        if (current.finishing) return false
        if (current.exerciseCountdown?.setId == setId && exerciseTimer != null) {
            command { exerciseTimer.finish(id, setId) }
            return true
        }
        val invalid = current.invalid.filter { it.setId == setId }.minByOrNull { it.field.ordinal }
        if (invalid != null) {
            _state.update { it.copy(error = R.string.invalid_set_values, focused = invalid, focusRequest = invalid) }; return false
        }
        val set = current.session?.exercises?.flatMap { it.sets }?.firstOrNull { it.id == setId } ?: return false
        val field = if (set.prescriptionSnapshot.minDurationSeconds != null) WorkoutField.DURATION else WorkoutField.REPS
        val key = WorkoutFieldKey(setId, field)
        val value = runCatching { parseWorkoutEdit(field, current.drafts[key] ?: setFieldText(set, field, current.settings.weightUnit), current.settings.weightUnit) }.getOrNull()
        val positive = when (value) {
            is SetValueEdit.Repetitions -> (value.count ?: 0) > 0
            is SetValueEdit.Duration -> (value.seconds ?: 0) > 0
            else -> false
        }
        if (!positive) {
            _state.update { it.copy(error = R.string.invalid_set_values, focused = key, focusRequest = key) }; return false
        }
        command { sessions.completeSet(setId) }
        return true
    }

    fun startExerciseTimer(setId: UUID, automaticRest: Boolean? = null) {
        if (_state.value.finishing || exerciseTimer == null) return
        val duration = WorkoutFieldKey(setId, WorkoutField.DURATION)
        _state.update { it.copy(drafts = it.drafts - duration, invalid = it.invalid - duration) }
        command { exerciseTimer.start(id, setId, automaticRest) }
    }

    fun configureExerciseTimer(automaticRest: Boolean) {
        if (exerciseTimer != null) command { exerciseTimer.configure(automaticRest) }
    }
    fun stopExerciseTimer() {
        if (exerciseTimer != null) command { exerciseTimer.stop(id) }
    }
    fun addExercise(exerciseId: UUID, addition: SessionExerciseAddition, saveToTemplate: Boolean) {
        if(!_state.value.finishing) command {
            val added=sessions.addExercise(id,exerciseId,addition,saveToTemplate)
            _state.update { it.copy(addedExerciseId=added) }
        }
    }
    fun addSet(exerciseId: UUID) { if (!_state.value.finishing) command { sessions.addSet(exerciseId); Unit } }
    fun removeSet(setId: UUID) {
        if (!_state.value.finishing) command {
            val token = sessions.performUndoable(id, UndoableWorkoutAction.RemoveExtra(setId))
            _state.update { it.copy(undo = WorkoutUndoNotice(token, R.string.ficha_set_removed)) }
            _state.update { it.copy(drafts = it.drafts.filterKeys { key -> key.setId != setId }, invalid = it.invalid.filterNot { key -> key.setId == setId }.toSet()) }
        }
    }
    fun adjustRest(delta: Int) { if (!_state.value.finishing) command { sessions.adjustRest(id, delta) } }
    fun skipRest() { if (!_state.value.finishing) command { sessions.skipRest(id) } }
    fun sessionNotes(notes: String) { if (!_state.value.finishing) command { sessions.updateSessionNotes(id, notes) } }
    fun exerciseNotes(exerciseId: UUID, notes: String) { if (!_state.value.finishing) command { sessions.updateExerciseNotes(exerciseId, notes) } }
    fun replace(exerciseId: UUID, replacement: UUID, future: Boolean) {
        if (!_state.value.finishing) command {
            if (future) sessions.replaceExercise(exerciseId, replacement, true)
            else {
                val token = sessions.performUndoable(id, UndoableWorkoutAction.Replace(exerciseId, replacement))
                _state.update { it.copy(undo = WorkoutUndoNotice(token, R.string.ficha_exercise_replaced)) }
            }
        }
    }
    fun uncomplete(setId: UUID) {
        if (!_state.value.finishing) command {
            val token = sessions.performUndoable(id, UndoableWorkoutAction.Uncomplete(setId))
            _state.update { it.copy(undo = WorkoutUndoNotice(token, R.string.ficha_set_unmarked)) }
        }
    }
    fun undo(token: UUID) {
        _state.update { it.copy(undo = null) }
        command { if (!sessions.undo(token)) _state.update { it.copy(error = R.string.ficha_undo_changed) } }
    }
    fun dismissUndo(token: UUID) { _state.update { if (it.undo?.token == token) it.copy(undo = null) else it } }
    fun discard() {
        if (_state.value.finishing || _state.value.pendingWrites > 0) return
        _state.update { it.copy(finishing = true, undo = null) }
        command { sessions.discardSession(id); exerciseTimer?.stop(id); timer.sync(null); _state.update { it.copy(discarded = true) } }
    }
    fun adjustmentKey(key: WorkoutFieldKey): String {
        val exercise = _state.value.session?.exercises?.firstOrNull { e -> e.sets.any { it.id == key.setId } }
        return "${exercise?.exerciseId ?: exercise?.id}:" + key.field.name + ":" + _state.value.settings.weightUnit.name
    }
    fun selectStep(key: WorkoutFieldKey, amount: Double) {
        val storedKey = adjustmentKey(key)
        _state.update { it.copy(adjustmentSteps = it.adjustmentSteps + (storedKey to amount)) }
        command { sessions.saveAdjustmentStep(storedKey, amount) }
    }

    fun move(exerciseId: UUID, destination: Int) { if (!_state.value.finishing) command { sessions.moveExercise(exerciseId, destination) } }
    fun reorder(orderedIds: List<UUID>, token: UUID) {
        if(_state.value.finishing)return
        command {
            try {
                sessions.reorderExercises(id,orderedIds)
                _state.update {it.copy(orderSavedToken=token)}
            } catch(error: IllegalArgumentException) {_state.update {it.copy(error=R.string.workout_reorder_changed)}}
        }
    }
    fun removeExercise(exerciseId: UUID) { if (!_state.value.finishing) command { sessions.removeExercise(exerciseId) } }
    fun showFinish() { _state.update { it.copy(finishSheet = true, focused = null, focusRequest = null) } }
    fun hideFinish() { if (!_state.value.finishing) _state.update { it.copy(finishSheet = false) } }
    fun finish() {
        if (_state.value.finishing) return
        if (_state.value.invalid.isNotEmpty()) { _state.update { it.copy(error = R.string.invalid_set_values, finishSheet = false) }; return }
        _state.update { it.copy(finishing = true) }
        command {
            sessions.finishSession(id)
            onWorkoutSaved()
            exerciseTimer?.stop(id)
        }
    }

    private fun command(action: suspend () -> Unit) {
        onWorkoutInteraction()
        _state.update { it.copy(pendingWrites = it.pendingWrites + 1, error = null) }
        val result = writes.submit(action)
        viewModelScope.launch {
            try { result.await()
            } catch (error: Exception) {
                failure(error, if (error is IllegalArgumentException) R.string.invalid_set_values else R.string.workout_save_error)
            } finally { _state.update { it.copy(pendingWrites = (it.pendingWrites - 1).coerceAtLeast(0)) } }
        }
    }
    private fun failure(error: Exception, resource: Int) {
        if (error is CancellationException) throw error
        _state.update { it.copy(error = resource, loading = false, finishing = false) }
    }
}
