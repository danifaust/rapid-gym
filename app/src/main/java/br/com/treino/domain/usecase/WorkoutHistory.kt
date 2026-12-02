package br.com.treino.domain.usecase

import br.com.treino.domain.model.ExerciseSession
import br.com.treino.domain.model.WorkoutSession
import java.util.UUID

fun finishedWorkouts(sessions: List<WorkoutSession>, query: String = ""): List<WorkoutSession> {
    val search = normalizeExerciseName(query)
    return sessions.filter { session ->
        session.finishedAt != null && (search.isEmpty() || normalizeExerciseName(session.workoutNameSnapshot).contains(search) ||
            session.exercises.any { normalizeExerciseName(it.exerciseNameSnapshot).contains(search) })
    }.sortedWith(compareByDescending<WorkoutSession> { it.startedAt }.thenBy { it.id })
}

data class ExerciseHistoryEntry(val workout: WorkoutSession, val exercise: ExerciseSession)

fun exerciseHistory(sessions: List<WorkoutSession>, exerciseId: UUID): List<ExerciseHistoryEntry> =
    finishedWorkouts(sessions).flatMap { workout ->
        workout.exercises.filter { it.exerciseId == exerciseId }.sortedBy { it.orderIndex }
            .map { ExerciseHistoryEntry(workout, it) }
    }
