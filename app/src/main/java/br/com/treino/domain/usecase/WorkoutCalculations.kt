package br.com.treino.domain.usecase

import br.com.treino.domain.model.*
import java.time.Duration
import java.time.Instant
import kotlin.math.ceil

fun selectNextWorkout(workouts: List<WorkoutTemplate>, sessions: List<WorkoutSession>): WorkoutTemplate? {
    val ordered = workouts.sortedWith(compareBy({ it.orderIndex }, { it.id }))
    if (ordered.isEmpty()) return null
    val ids = ordered.map { it.id }.toSet()
    val latest = sessions.filter { it.finishedAt != null && it.workoutTemplateId in ids }
        .maxWithOrNull(compareBy({ it.finishedAt }, { it.startedAt }, { it.id }))
    val index = ordered.indexOfFirst { it.id == latest?.workoutTemplateId }
    return ordered[(index + 1) % ordered.size]
}

data class WorkoutSummary(val elapsedSeconds: Long, val exercises: Int, val completedSets: Int, val pendingSets: Int, val volumeKg: Double)

fun summarizeWorkout(session: WorkoutSession, now: Instant): WorkoutSummary {
    val sets = session.exercises.flatMap { it.sets }.filter { it.setType == SetType.WORKING }
    return WorkoutSummary(Duration.between(session.startedAt, session.finishedAt ?: now).seconds.coerceAtLeast(0),
        session.exercises.count { e -> e.sets.any { it.status == SetStatus.COMPLETED } },
        sets.count { it.status == SetStatus.COMPLETED },
        sets.count { it.status == SetStatus.PENDING || it.status == SetStatus.ACTIVE },
        sets.filter { it.status == SetStatus.COMPLETED }.sumOf { (it.weightKg ?: 0.0) * (it.reps ?: 0) })
}

fun remainingRestSeconds(deadline: Instant?, now: Instant): Long = if (deadline == null) 0
    else ceil(Duration.between(now, deadline).toMillis() / 1000.0).toLong().coerceAtLeast(0)
