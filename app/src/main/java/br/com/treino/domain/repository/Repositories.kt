package br.com.treino.domain.repository

import br.com.treino.domain.model.*
import java.util.UUID
import java.time.Instant
import kotlinx.coroutines.flow.Flow

interface ProgramRepository {
    fun observePrograms(): Flow<List<Program>>
    suspend fun getProgram(id: UUID): Program?
    /** Saves a whole ordered template tree atomically. Existing history is untouched. */
    suspend fun saveProgram(program: Program)
    suspend fun deleteProgram(id: UUID)
    /** Confirms a reviewed import atomically; rejects a stale exercise catalogue. */
    suspend fun importProgram(program: Program, newExercises: List<Exercise>, expectedCatalog: List<Exercise>)
}

interface ExerciseRepository {
    fun observeExercises(): Flow<List<Exercise>>
    suspend fun getExercise(id: UUID): Exercise?
    suspend fun saveExercise(exercise: Exercise)
    suspend fun ensureBuiltIns(exercises: List<Exercise>)
}

interface SessionRepository {
    fun observeSessions(): Flow<List<WorkoutSession>>
    fun observeActiveSession(): Flow<WorkoutSession?>
    fun observeSession(id: UUID): Flow<WorkoutSession?>
    suspend fun getSession(id: UUID): WorkoutSession?
    suspend fun getPreviousExercise(exerciseId: UUID, excludingSessionId: UUID): ExerciseSession?
    /** Repeated starts of the same active template return the existing session. */
    suspend fun startSession(workoutTemplateId: UUID): UUID
    suspend fun updateSet(id: UUID, weightKg: Double?, reps: Int?, durationSeconds: Int?)
    suspend fun editSet(id: UUID, edit: SetValueEdit)
    suspend fun completeSet(id: UUID)
    suspend fun completeTimedSet(id: UUID, durationSeconds: Int, startRest: Boolean): Boolean
    suspend fun addSet(exerciseSessionId: UUID): UUID
    suspend fun addExercise(sessionId: UUID, exerciseId: UUID, addition: SessionExerciseAddition, saveToTemplate: Boolean): UUID { error("Unsupported operation") }
    suspend fun removeAddedSet(id: UUID)
    suspend fun adjustRest(sessionId: UUID, deltaSeconds: Int)
    suspend fun skipRest(sessionId: UUID)
    /** Atomically acknowledges one expired deadline, so UI and background alarms cannot alert twice. */
    suspend fun consumeRest(sessionId: UUID, expectedDeadline: Instant): Boolean
    suspend fun finishSession(id: UUID, notes: String? = null)
    suspend fun finishIdleSession(id: UUID, cutoff: Instant, stillIdle: () -> Boolean): Boolean
    suspend fun updateSessionNotes(id: UUID, notes: String)
    suspend fun updateExerciseNotes(id: UUID, notes: String)
    suspend fun replaceExercise(id: UUID, exerciseId: UUID, futureTemplate: Boolean)
    suspend fun moveExercise(id: UUID, destination: Int)
    suspend fun reorderExercises(sessionId: UUID, orderedIds: List<UUID>)
    suspend fun removeExercise(id: UUID)
    suspend fun uncompleteSet(id: UUID) { error("Unsupported operation") }
    suspend fun discardSession(id: UUID) { error("Unsupported operation") }
    suspend fun performUndoable(sessionId: UUID, action: UndoableWorkoutAction): UUID { error("Unsupported operation") }
    suspend fun undo(token: UUID): Boolean = false
    fun observeAdjustmentSteps(): Flow<Map<String, Double>> = kotlinx.coroutines.flow.flowOf(emptyMap())
    suspend fun saveAdjustmentStep(key: String, amount: Double) {}
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun setRestTimerEnabled(enabled: Boolean)
    suspend fun setVibrationEnabled(enabled: Boolean)
    suspend fun setTimerSoundEnabled(enabled: Boolean)
    suspend fun setWeightUnit(unit: WeightUnit)
    suspend fun setTheme(theme: AppTheme)
    suspend fun replaceAll(settings: AppSettings)
}
