package br.com.treino.data.dao

import androidx.room.Embedded
import androidx.room.Relation
import br.com.treino.data.entity.*

data class ExerciseRow(
    @Embedded val exercise: ExerciseEntity,
    @Relation(parentColumn = "id", entityColumn = "exerciseId") val aliases: List<ExerciseAliasEntity>,
)

data class ExerciseTemplateRow(
    @Embedded val exercise: WorkoutExerciseTemplateEntity,
    @Relation(parentColumn = "id", entityColumn = "workoutExerciseTemplateId") val sets: List<SetTemplateEntity>,
)

data class WorkoutTemplateRow(
    @Embedded val workout: WorkoutTemplateEntity,
    @Relation(entity = WorkoutExerciseTemplateEntity::class, parentColumn = "id", entityColumn = "workoutTemplateId")
    val exercises: List<ExerciseTemplateRow>,
)

data class ProgramRow(
    @Embedded val program: ProgramEntity,
    @Relation(entity = WorkoutTemplateEntity::class, parentColumn = "id", entityColumn = "programId")
    val workouts: List<WorkoutTemplateRow>,
)

data class ExerciseSessionRow(
    @Embedded val exercise: ExerciseSessionEntity,
    @Relation(parentColumn = "id", entityColumn = "exerciseSessionId") val sets: List<SetLogEntity>,
)

data class SessionRow(
    @Embedded val session: WorkoutSessionEntity,
    @Relation(entity = ExerciseSessionEntity::class, parentColumn = "id", entityColumn = "workoutSessionId")
    val exercises: List<ExerciseSessionRow>,
)
