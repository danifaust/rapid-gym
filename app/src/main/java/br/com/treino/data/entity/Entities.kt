package br.com.treino.data.entity

import androidx.room.*
import br.com.treino.domain.model.SetStatus
import br.com.treino.domain.model.SetType
import java.time.Instant
import java.util.UUID

@Entity(tableName = "programs")
data class ProgramEntity(
    @PrimaryKey val id: UUID,
    val name: String,
    val description: String,
    val createdAt: Instant,
    val updatedAt: Instant,
)

@Entity(
    tableName = "workout_templates",
    foreignKeys = [ForeignKey(ProgramEntity::class, ["id"], ["programId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["programId", "orderIndex"], unique = true)],
)
data class WorkoutTemplateEntity(
    @PrimaryKey val id: UUID,
    val programId: UUID,
    val name: String,
    val orderIndex: Int,
)

@Entity(tableName = "exercises", indices = [Index("normalizedName")])
data class ExerciseEntity(
    @PrimaryKey val id: UUID,
    val displayName: String,
    val normalizedName: String,
    val equipment: String,
    val notes: String,
    val isCustom: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
)

@Entity(
    tableName = "exercise_aliases",
    foreignKeys = [ForeignKey(ExerciseEntity::class, ["id"], ["exerciseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("exerciseId"), Index("normalizedAlias")],
)
data class ExerciseAliasEntity(
    @PrimaryKey val id: UUID,
    val exerciseId: UUID,
    val alias: String,
    val normalizedAlias: String,
)

@Entity(
    tableName = "workout_exercise_templates",
    foreignKeys = [
        ForeignKey(WorkoutTemplateEntity::class, ["id"], ["workoutTemplateId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(ExerciseEntity::class, ["id"], ["exerciseId"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index(value = ["workoutTemplateId", "orderIndex"], unique = true), Index("exerciseId")],
)
data class WorkoutExerciseTemplateEntity(
    @PrimaryKey val id: UUID,
    val workoutTemplateId: UUID,
    val exerciseId: UUID,
    val orderIndex: Int,
    val notes: String,
    val restSeconds: Int,
)

/** Embedded columns keep prescriptions queryable, independent from exchange JSON. */
data class PrescriptionColumns(
    val minReps: Int?,
    val maxReps: Int?,
    val targetReps: Int?,
    val minDurationSeconds: Int?,
    val maxDurationSeconds: Int?,
)

@Entity(
    tableName = "set_templates",
    foreignKeys = [ForeignKey(WorkoutExerciseTemplateEntity::class, ["id"], ["workoutExerciseTemplateId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["workoutExerciseTemplateId", "orderIndex"], unique = true)],
)
data class SetTemplateEntity(
    @PrimaryKey val id: UUID,
    val workoutExerciseTemplateId: UUID,
    val orderIndex: Int,
    val setType: SetType,
    @Embedded val prescription: PrescriptionColumns,
)

@Entity(
    tableName = "workout_sessions",
    foreignKeys = [ForeignKey(WorkoutTemplateEntity::class, ["id"], ["workoutTemplateId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("workoutTemplateId"), Index("finishedAt"), Index("startedAt")],
)
data class WorkoutSessionEntity(
    @PrimaryKey val id: UUID,
    val workoutTemplateId: UUID?,
    val workoutNameSnapshot: String,
    val startedAt: Instant,
    val finishedAt: Instant?,
    val notes: String,
    val restEndsAt: Instant?,
    val restExpiredAt: Instant? = null,
)

@Entity(
    tableName = "exercise_sessions",
    foreignKeys = [
        ForeignKey(WorkoutSessionEntity::class, ["id"], ["workoutSessionId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(ExerciseEntity::class, ["id"], ["exerciseId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(WorkoutExerciseTemplateEntity::class, ["id"], ["sourceTemplateId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index(value = ["workoutSessionId", "orderIndex"], unique = true), Index("exerciseId"), Index("sourceTemplateId")],
)
data class ExerciseSessionEntity(
    @PrimaryKey val id: UUID,
    val workoutSessionId: UUID,
    val exerciseId: UUID?,
    val sourceTemplateId: UUID?,
    val exerciseNameSnapshot: String,
    val equipmentSnapshot: String,
    val orderIndex: Int,
    val notes: String,
    val restSecondsSnapshot: Int,
    @ColumnInfo(defaultValue = "0") val isTemporary: Boolean = false,
    @ColumnInfo(defaultValue = "0") val recordedBeforeReplacement: Boolean = false,
)

@Entity(
    tableName = "set_logs",
    foreignKeys = [ForeignKey(ExerciseSessionEntity::class, ["id"], ["exerciseSessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["exerciseSessionId", "orderIndex"], unique = true), Index("completedAt")],
)
data class SetLogEntity(
    @PrimaryKey val id: UUID,
    val exerciseSessionId: UUID,
    val orderIndex: Int,
    val setType: SetType,
    @Embedded(prefix = "target_") val prescription: PrescriptionColumns,
    val weightKg: Double?,
    val reps: Int?,
    val durationSeconds: Int?,
    val status: SetStatus,
    val completedAt: Instant?,
    val isAdded: Boolean,
    @ColumnInfo(defaultValue = "0") val weightEdited: Boolean = false,
    @ColumnInfo(defaultValue = "0") val repsEdited: Boolean = false,
    @ColumnInfo(defaultValue = "0") val durationEdited: Boolean = false,
)

@Entity(tableName = "adjustment_steps")
data class AdjustmentStepEntity(@PrimaryKey val key: String, val amount: Double)
