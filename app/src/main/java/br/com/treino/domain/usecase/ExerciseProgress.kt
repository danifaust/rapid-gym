package br.com.treino.domain.usecase

import br.com.treino.domain.model.*
import java.time.Instant
import java.util.UUID

enum class ProgressMetric { LOAD, VOLUME, REPS, DURATION }

data class ExerciseProgressPoint(val sessionId: UUID, val date: Instant, val workout: String,
    val maxWeightKg: Double?, val volumeKg: Double?, val maxReps: Int?, val maxDurationSeconds: Int?) {
    fun value(metric: ProgressMetric): Double? = when(metric) {
        ProgressMetric.LOAD -> maxWeightKg
        ProgressMetric.VOLUME -> volumeKg
        ProgressMetric.REPS -> maxReps?.toDouble()
        ProgressMetric.DURATION -> maxDurationSeconds?.toDouble()
    }
}

private fun SetLog.isResult() = setType == SetType.WORKING && status == SetStatus.COMPLETED &&
    ((reps ?: 0) > 0 || (durationSeconds ?: 0) > 0)

/** One point per workout, including repeated blocks of the same exercise. Stored kg never changes. */
fun exerciseProgress(sessions: List<WorkoutSession>, exerciseId: UUID): List<ExerciseProgressPoint> = sessions
    .filter { it.finishedAt != null }.mapNotNull { workout ->
        val sets = workout.exercises.filter { it.exerciseId == exerciseId }.flatMap { it.sets }.filter { it.isResult() }
        if(sets.isEmpty()) null else {
            val loaded = sets.filter { (it.weightKg ?: 0.0) > 0.0 && (it.reps ?: 0) > 0 }
            ExerciseProgressPoint(workout.id, workout.startedAt, workout.workoutNameSnapshot,
                loaded.maxOfOrNull { it.weightKg!! }, loaded.takeIf { it.isNotEmpty() }?.sumOf { it.weightKg!! * it.reps!! },
                sets.mapNotNull { it.reps }.maxOrNull(), sets.mapNotNull { it.durationSeconds }.maxOrNull())
        }
    }.sortedWith(compareBy({ it.date }, { it.sessionId }))

fun progressInPeriod(points: List<ExerciseProgressPoint>, days: Int?, now: Instant) =
    if(days == null) points else points.filter { !it.date.isBefore(now.minusSeconds(days.toLong()*86400)) }

data class SetAchievement(val loadRecord: Boolean = false, val repsRecord: Boolean = false,
    val durationRecord: Boolean = false, val weightDeltaKg: Double? = null)

/** A baseline is established by the first result; a subsequent improvement earns a record. */
class ExerciseRecordBaseline private constructor(private val results: Map<UUID, List<SetLog>>) {
    companion object {
        fun from(sessions: List<WorkoutSession>, before: Instant): ExerciseRecordBaseline = ExerciseRecordBaseline(
            sessions.filter { it.finishedAt != null && it.finishedAt <= before }.flatMap { it.exercises }
                .filter { it.exerciseId != null }.groupBy { it.exerciseId!! }
                .mapValues { (_, exercises) -> exercises.flatMap { it.sets }.filter { it.isResult() } })
    }

    fun achievements(session: WorkoutSession): Map<UUID, SetAchievement> {
        val answer = mutableMapOf<UUID, SetAchievement>()
        session.exercises.filter { it.exerciseId != null }.groupBy { it.exerciseId!! }.forEach { (exerciseId, blocks) ->
            val earlier = results[exerciseId].orEmpty().toMutableList()
            var previous: SetLog? = null
            blocks.sortedBy { it.orderIndex }.flatMap { it.sets.sortedBy { s -> s.orderIndex } }
                .filter { it.isResult() }.sortedBy { it.completedAt ?: session.startedAt }.forEach { set ->
                    val weight = set.weightKg ?: 0.0
                    val historicalLoad = earlier.filter { (it.reps ?: 0) > 0 }.mapNotNull { it.weightKg }.filter { it > 0 }.maxOrNull()
                    val sameLoadReps = earlier.filter { kotlin.math.abs((it.weightKg ?: 0.0) - weight) < .000001 }
                        .mapNotNull { it.reps }.maxOrNull()
                    val duration = earlier.mapNotNull { it.durationSeconds }.maxOrNull()
                    val delta = previous?.takeIf { (it.reps ?: 0) > 0 && (set.reps ?: 0) > 0 }
                        ?.let { weight - (it.weightKg ?: 0.0) }?.takeIf { kotlin.math.abs(it) > .000001 }
                    answer[set.id] = SetAchievement(
                        loadRecord = (set.reps ?: 0) > 0 && historicalLoad != null && weight > historicalLoad + .000001,
                        repsRecord = set.reps != null && sameLoadReps != null && set.reps > sameLoadReps,
                        durationRecord = set.durationSeconds != null && duration != null && set.durationSeconds > duration,
                        weightDeltaKg = delta)
                    earlier += set; previous = set
                }
        }
        return answer
    }
}
