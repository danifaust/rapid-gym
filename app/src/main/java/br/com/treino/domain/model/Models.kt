package br.com.treino.domain.model

import java.time.Instant
import java.util.UUID

data class Program(
    val id: UUID,
    val name: String,
    val description: String,
    val createdAt: Instant,
    val updatedAt: Instant,
    val workouts: List<WorkoutTemplate>,
)

data class WorkoutTemplate(
    val id: UUID,
    val programId: UUID,
    val name: String,
    val orderIndex: Int,
    val exercises: List<WorkoutExerciseTemplate>,
)

data class WorkoutExerciseTemplate(
    val id: UUID,
    val workoutTemplateId: UUID,
    val exerciseId: UUID,
    val orderIndex: Int,
    val notes: String = "",
    val restSeconds: Int = 60,
    val sets: List<SetTemplate>,
)

enum class SetType { WORKING, WARMUP }
enum class SetStatus { PENDING, ACTIVE, COMPLETED, SKIPPED }

/** A prescription has either repetition targets or a duration range, never a load. */
data class SetPrescription(
    val minReps: Int? = null,
    val maxReps: Int? = null,
    val targetReps: Int? = null,
    val minDurationSeconds: Int? = null,
    val maxDurationSeconds: Int? = null,
) {
    fun validate() {
        val reps = minReps != null || maxReps != null || targetReps != null
        val duration = minDurationSeconds != null || maxDurationSeconds != null
        require(reps.xor(duration)) { "Specify repetitions or duration" }
        require(listOfNotNull(minReps, maxReps, targetReps, minDurationSeconds, maxDurationSeconds).all { it > 0 })
        require((minReps == null) == (maxReps == null)) { "Both repetition bounds are required" }
        require((minDurationSeconds == null) == (maxDurationSeconds == null)) { "Both duration bounds are required" }
        require(minReps == null || minReps <= maxReps!!)
        require(minDurationSeconds == null || minDurationSeconds <= maxDurationSeconds!!)
        require(targetReps == null || minReps == null || targetReps in minReps..maxReps!!)
    }
}

data class SetTemplate(
    val id: UUID,
    val workoutExerciseTemplateId: UUID,
    val orderIndex: Int,
    val setType: SetType = SetType.WORKING,
    val prescription: SetPrescription,
)

data class Exercise(
    val id: UUID,
    val displayName: String,
    val normalizedName: String,
    val equipment: String,
    val notes: String,
    val isCustom: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
    val aliases: List<ExerciseAlias> = emptyList(),
)

data class ExerciseAlias(val id: UUID, val exerciseId: UUID, val alias: String, val normalizedAlias: String)

data class WorkoutSession(
    val id: UUID,
    val workoutTemplateId: UUID?,
    val workoutNameSnapshot: String,
    val startedAt: Instant,
    val finishedAt: Instant?,
    val notes: String,
    val restEndsAt: Instant?,
    val exercises: List<ExerciseSession>,
    val restExpiredAt: Instant? = null,
)

data class ExerciseSession(
    val id: UUID,
    val workoutSessionId: UUID,
    val exerciseId: UUID?,
    val sourceTemplateId: UUID?,
    val exerciseNameSnapshot: String,
    val equipmentSnapshot: String,
    val orderIndex: Int,
    val notes: String,
    val restSecondsSnapshot: Int,
    val sets: List<SetLog>,
    val isTemporary: Boolean = false,
    val recordedBeforeReplacement: Boolean = false,
)

data class SetLog(
    val id: UUID,
    val exerciseSessionId: UUID,
    val orderIndex: Int,
    val setType: SetType,
    val prescriptionSnapshot: SetPrescription,
    val weightKg: Double?,
    val reps: Int?,
    val durationSeconds: Int?,
    val status: SetStatus,
    val completedAt: Instant?,
    val isAdded: Boolean = false,
    val weightEdited: Boolean = false,
    val repsEdited: Boolean = false,
    val durationEdited: Boolean = false,
)
