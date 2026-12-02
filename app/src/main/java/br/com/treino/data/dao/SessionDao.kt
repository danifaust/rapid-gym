package br.com.treino.data.dao

import androidx.room.*
import br.com.treino.data.entity.*
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {
    @Transaction @Query("SELECT * FROM workout_sessions ORDER BY startedAt DESC, id")
    fun observeSessions(): Flow<List<SessionRow>>
    @Transaction @Query("SELECT * FROM workout_sessions WHERE finishedAt IS NULL ORDER BY startedAt DESC, id LIMIT 1")
    fun observeActiveSession(): Flow<SessionRow?>
    @Transaction @Query("SELECT * FROM workout_sessions WHERE finishedAt IS NULL ORDER BY startedAt DESC, id LIMIT 1")
    suspend fun getActiveSession(): SessionRow?
    @Transaction @Query("SELECT * FROM workout_sessions WHERE id = :id")
    suspend fun getSession(id: UUID): SessionRow?
    @Transaction @Query("SELECT * FROM workout_sessions WHERE id = :id")
    fun observeSession(id: UUID): Flow<SessionRow?>
    @Query("SELECT * FROM set_logs WHERE exerciseSessionId = :id ORDER BY orderIndex")
    suspend fun getSets(id: UUID): List<SetLogEntity>
    @Query("SELECT * FROM set_logs WHERE id = :id") suspend fun getSet(id: UUID): SetLogEntity?
    @Query("SELECT * FROM exercise_sessions WHERE id = :id") suspend fun getExerciseSession(id: UUID): ExerciseSessionEntity?

    @Transaction
    @Query("""SELECT e.* FROM exercise_sessions e
        INNER JOIN workout_sessions w ON w.id = e.workoutSessionId
        WHERE e.exerciseId = :exerciseId AND w.finishedAt IS NOT NULL AND (:excludingSessionId IS NULL OR w.id != :excludingSessionId)
        ORDER BY w.finishedAt DESC, e.orderIndex DESC, e.id LIMIT 1""")
    suspend fun getLatestExercise(exerciseId: UUID, excludingSessionId: UUID?): ExerciseSessionRow?

    @Insert suspend fun insertSession(row: WorkoutSessionEntity)
    @Insert suspend fun insertExercises(rows: List<ExerciseSessionEntity>)
    @Insert suspend fun insertSets(rows: List<SetLogEntity>)
    @Update suspend fun updateExercise(row: ExerciseSessionEntity)
    @Query("DELETE FROM set_logs WHERE exerciseSessionId = :id") suspend fun deleteExerciseSets(id: UUID)
    @Query("DELETE FROM exercise_sessions WHERE id = :id") suspend fun deleteExercise(id: UUID)
    @Query("UPDATE exercise_sessions SET orderIndex = -orderIndex - 1 WHERE workoutSessionId = :id") suspend fun vacateExerciseOrder(id: UUID)
    @Query("UPDATE workout_sessions SET notes = :notes WHERE id = :id AND finishedAt IS NULL") suspend fun updateNotes(id: UUID, notes: String)
    @Update suspend fun updateSet(row: SetLogEntity)
    @Query("DELETE FROM set_logs WHERE id = :id") suspend fun deleteSet(id: UUID)
    @Query("UPDATE set_logs SET orderIndex = -orderIndex - 1 WHERE exerciseSessionId = :id AND orderIndex > :removedIndex")
    suspend fun vacateSetOrderingGap(id: UUID, removedIndex: Int)
    @Query("UPDATE set_logs SET orderIndex = -orderIndex - 2 WHERE exerciseSessionId = :id AND orderIndex < 0")
    suspend fun closeSetOrderingGap(id: UUID)
    @Query("UPDATE workout_sessions SET restEndsAt = :deadline, restExpiredAt = NULL WHERE id = :id")
    suspend fun setRestDeadline(id: UUID, deadline: Instant?)
    @Query("""UPDATE workout_sessions SET finishedAt = :at, notes = :notes, restEndsAt = NULL, restExpiredAt = NULL
        WHERE id = :id AND finishedAt IS NULL""")
    suspend fun finishSession(id: UUID, at: Instant, notes: String)
    @Query("""UPDATE set_logs SET status = 'SKIPPED' WHERE exerciseSessionId IN
        (SELECT id FROM exercise_sessions WHERE workoutSessionId = :id) AND status IN ('PENDING', 'ACTIVE')""")
    suspend fun skipRemainingSets(id: UUID)

    @Query("UPDATE workout_sessions SET restEndsAt = NULL, restExpiredAt = :deadline WHERE id = :id")
    suspend fun expireRest(id: UUID, deadline: Instant)
    @Query("DELETE FROM workout_sessions WHERE id = :id AND finishedAt IS NULL") suspend fun discardSession(id: UUID)
    @Query("SELECT * FROM adjustment_steps ORDER BY `key`") fun observeSteps(): Flow<List<AdjustmentStepEntity>>
    @Query("SELECT * FROM adjustment_steps ORDER BY `key`") suspend fun getSteps(): List<AdjustmentStepEntity>
    @Upsert suspend fun saveStep(row: AdjustmentStepEntity)
    @Query("DELETE FROM adjustment_steps") suspend fun clearSteps()
}
