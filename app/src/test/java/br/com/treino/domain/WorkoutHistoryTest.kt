package br.com.treino.domain

import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.*
import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class WorkoutHistoryTest {
    private val at = Instant.parse("2026-11-11T12:00:00Z")
    private val exerciseId = UUID.randomUUID()
    private fun session(name: String, seconds: Long, finished: Boolean = true, id: UUID? = exerciseId, exerciseName: String = "Elevação lateral"): WorkoutSession {
        val workoutId = UUID.randomUUID()
        val exercise = ExerciseSession(UUID.randomUUID(), workoutId, id, null, exerciseName, "", 0, "", 60, emptyList())
        return WorkoutSession(workoutId, null, name, at.plusSeconds(seconds), if (finished) at.plusSeconds(seconds + 60) else null, "", null, listOf(exercise))
    }

    @Test fun onlyFinishedWorkoutsAreShownNewestFirstAndCanBeSearchedBySnapshotNames() {
        val first = session("Treino A", 0)
        val second = session("Treino B", 100, exerciseName = "Supino")
        val active = session("Treino em andamento", 200, false)
        assertEquals(listOf(second, first), finishedWorkouts(listOf(first, active, second)))
        assertEquals(listOf(first), finishedWorkouts(listOf(first, second), " ELEVAÇÃO  LATERAL "))
        assertEquals(listOf(second), finishedWorkouts(listOf(first, second), "treino b"))
        assertTrue(finishedWorkouts(listOf(active), "Treino").isEmpty())
        assertTrue(finishedWorkouts(listOf(first), "Inexistente").isEmpty())
    }

    @Test fun exerciseHistoryUsesStableIdentityAcrossRenamesAndIgnoresOtherIdentitiesAndActiveSessions() {
        val old = session("A", 0, exerciseName = "Nome antigo")
        val recent = session("B", 100, exerciseName = "Nome novo")
        val sameNameOtherId = session("C", 200, id = UUID.randomUUID(), exerciseName = "Nome novo")
        val active = session("D", 300, false)
        val detached = session("E", 400, id = null)
        val result = exerciseHistory(listOf(active, sameNameOtherId, old, recent, detached), exerciseId)
        assertEquals(listOf(recent, old), result.map { it.workout })
        assertEquals(listOf("Nome novo", "Nome antigo"), result.map { it.exercise.exerciseNameSnapshot })
    }

    @Test fun repeatedExerciseOccurrencesRetainTheirOwnOrderAndResults() {
        val original = session("A", 0)
        val second = original.exercises.single().copy(id = UUID.randomUUID(), orderIndex = 1, notes = "Second occurrence")
        val workout = original.copy(exercises = listOf(second, original.exercises.single()))
        assertEquals(listOf(0, 1), exerciseHistory(listOf(workout), exerciseId).map { it.exercise.orderIndex })
    }
}
