package br.com.treino.data.dao

import androidx.room.*
import br.com.treino.data.entity.*
import java.util.UUID
import kotlinx.coroutines.flow.Flow

@Dao
interface ProgramDao {
    @Transaction @Query("SELECT * FROM programs ORDER BY createdAt, id")
    fun observePrograms(): Flow<List<ProgramRow>>

    @Transaction @Query("SELECT * FROM programs WHERE id = :id")
    suspend fun getProgram(id: UUID): ProgramRow?

    @Transaction @Query("SELECT * FROM workout_templates WHERE id = :id")
    suspend fun getWorkout(id: UUID): WorkoutTemplateRow?

    @Query("SELECT * FROM workout_exercise_templates WHERE id = :id")
    suspend fun getExerciseTemplate(id: UUID): WorkoutExerciseTemplateEntity?
    @Query("SELECT * FROM set_templates WHERE id = :id")
    suspend fun getSetTemplate(id: UUID): SetTemplateEntity?

    @Upsert suspend fun upsertProgram(row: ProgramEntity)
    @Upsert suspend fun upsertWorkouts(rows: List<WorkoutTemplateEntity>)
    @Upsert suspend fun upsertExercises(rows: List<WorkoutExerciseTemplateEntity>)
    @Upsert suspend fun upsertSets(rows: List<SetTemplateEntity>)

    // Vacate ordering slots inside a transaction before reorder/upsert, without deleting linked rows.
    @Query("UPDATE workout_templates SET orderIndex = -orderIndex - 1 WHERE programId = :id")
    suspend fun vacateWorkouts(id: UUID)
    @Query("UPDATE workout_exercise_templates SET orderIndex = -orderIndex - 1 WHERE workoutTemplateId = :id")
    suspend fun vacateExercises(id: UUID)
    @Query("UPDATE set_templates SET orderIndex = -orderIndex - 1 WHERE workoutExerciseTemplateId = :id")
    suspend fun vacateSets(id: UUID)

    @Query("DELETE FROM workout_templates WHERE programId = :id AND id NOT IN (:keep)")
    suspend fun removeOtherWorkouts(id: UUID, keep: List<UUID>)
    @Query("DELETE FROM workout_exercise_templates WHERE workoutTemplateId = :id AND id NOT IN (:keep)")
    suspend fun removeOtherExercises(id: UUID, keep: List<UUID>)
    @Query("DELETE FROM set_templates WHERE workoutExerciseTemplateId = :id AND id NOT IN (:keep)")
    suspend fun removeOtherSets(id: UUID, keep: List<UUID>)
    @Query("DELETE FROM programs WHERE id = :id") suspend fun deleteProgram(id: UUID)
}
