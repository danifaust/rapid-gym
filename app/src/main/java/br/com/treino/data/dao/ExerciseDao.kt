package br.com.treino.data.dao

import androidx.room.*
import br.com.treino.data.entity.*
import java.util.UUID
import kotlinx.coroutines.flow.Flow

@Dao
interface ExerciseDao {
    @Transaction @Query("SELECT * FROM exercises ORDER BY normalizedName, id")
    fun observeExercises(): Flow<List<ExerciseRow>>
    @Transaction @Query("SELECT * FROM exercises ORDER BY normalizedName, id")
    suspend fun getExercises(): List<ExerciseRow>
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfMissing(rows: List<ExerciseEntity>)
    @Transaction @Query("SELECT * FROM exercises WHERE id = :id")
    suspend fun getExercise(id: UUID): ExerciseRow?
    @Upsert suspend fun upsertExercise(row: ExerciseEntity)
    @Insert suspend fun insertAliases(rows: List<ExerciseAliasEntity>)
    @Query("DELETE FROM exercise_aliases WHERE exerciseId = :id") suspend fun deleteAliases(id: UUID)
}
