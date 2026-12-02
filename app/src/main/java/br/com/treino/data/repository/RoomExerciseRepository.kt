package br.com.treino.data.repository

import androidx.room.withTransaction
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.entity.ExerciseAliasEntity
import br.com.treino.data.entity.ExerciseEntity
import br.com.treino.data.mapper.toDomain
import br.com.treino.domain.model.Exercise
import br.com.treino.domain.repository.ExerciseRepository
import br.com.treino.domain.usecase.normalizeExerciseName
import java.util.UUID
import kotlinx.coroutines.flow.map

class RoomExerciseRepository(private val db: TreinoDatabase) : ExerciseRepository {
    override fun observeExercises() = db.exercises().observeExercises().map { rows -> rows.map { it.toDomain() } }
    override suspend fun getExercise(id: UUID) = db.exercises().getExercise(id)?.toDomain()

    override suspend fun ensureBuiltIns(exercises: List<Exercise>) {
        require(exercises.all { !it.isCustom && it.displayName.isNotBlank() && it.aliases.isEmpty() })
        db.withTransaction {
            db.exercises().insertIfMissing(exercises.map {
                ExerciseEntity(it.id, it.displayName, normalizeExerciseName(it.displayName),
                    it.equipment, it.notes, false, it.createdAt, it.updatedAt)
            })
        }
    }

    override suspend fun saveExercise(exercise: Exercise) {
        require(exercise.displayName.isNotBlank())
        require(exercise.displayName.length <= 300 && exercise.equipment.length <= 300 && exercise.notes.length <= 10_000)
        require(exercise.aliases.size <= 100 && exercise.aliases.all { it.alias.length <= 300 })
        require(exercise.updatedAt >= exercise.createdAt)
        require(exercise.aliases.map { it.id }.distinct().size == exercise.aliases.size)
        require(exercise.aliases.all { it.exerciseId == exercise.id && it.alias.isNotBlank() })
        db.withTransaction {
            val original = db.exercises().getExercise(exercise.id)?.exercise
            db.exercises().upsertExercise(ExerciseEntity(exercise.id, exercise.displayName,
                normalizeExerciseName(exercise.displayName), exercise.equipment, exercise.notes,
                exercise.isCustom, original?.createdAt ?: exercise.createdAt, exercise.updatedAt))
            db.exercises().deleteAliases(exercise.id)
            db.exercises().insertAliases(exercise.aliases.map {
                ExerciseAliasEntity(it.id, it.exerciseId, it.alias, normalizeExerciseName(it.alias))
            })
        }
    }
}
