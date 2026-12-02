package br.com.treino.domain

import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.*
import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class WorkoutCalculationsTest {
    private val program = UUID.randomUUID()
    private val workouts = (0..2).map { WorkoutTemplate(UUID.randomUUID(), program, "ABC"[it].toString(), it, emptyList()) }
    private val now = Instant.parse("2026-11-11T00:00:00Z")
    private fun session(template: UUID?, finished: Instant?) = WorkoutSession(UUID.randomUUID(), template, "Snapshot", now.minusSeconds(3600), finished, "", null, emptyList())

    @Test fun choosesNextByCompletedSequenceAndWrapsAround() {
        assertEquals(workouts[0], selectNextWorkout(workouts, emptyList()))
        assertEquals(workouts[2], selectNextWorkout(workouts, listOf(session(workouts[1].id, now))))
        assertEquals(workouts[0], selectNextWorkout(workouts, listOf(session(workouts[2].id, now))))
    }
    @Test fun ignoresUnfinishedAndOtherProgramsAndUsesFinishTimestamp() {
        val history = listOf(session(workouts[2].id, now.minusSeconds(100)), session(workouts[0].id, now),
            session(workouts[1].id, null), session(UUID.randomUUID(), now.plusSeconds(10)), session(null, now.plusSeconds(20)))
        assertEquals(workouts[1], selectNextWorkout(workouts.reversed(), history))
        assertNull(selectNextWorkout(emptyList(), history))
    }
    @Test fun remainingRestRoundsUpAndClampsAtZero() {
        assertEquals(1L, remainingRestSeconds(now.plusMillis(1), now))
        assertEquals(60L, remainingRestSeconds(now.plusSeconds(60), now))
        assertEquals(0L, remainingRestSeconds(now.minusSeconds(1), now))
        assertEquals(0L, remainingRestSeconds(null, now))
    }
    @Test fun summaryUsesCompletedResultsWithoutCountingPendingSuggestions() {
        val exerciseId = UUID.randomUUID()
        val sid = UUID.randomUUID()
        val p = SetPrescription(minReps = 6, maxReps = 10)
        fun set(index: Int, status: SetStatus) = SetLog(UUID.randomUUID(), exerciseId, index, SetType.WORKING, p, 22.0, 10, null, status,
            if (status == SetStatus.COMPLETED) now else null)
        val exercise = ExerciseSession(exerciseId, sid, null, null, "Old exercise name", "dumbbell", 0, "", 60,
            listOf(set(0, SetStatus.COMPLETED), set(1, SetStatus.PENDING), set(2, SetStatus.SKIPPED)))
        val s = WorkoutSession(sid, null, "Old workout", now.minusSeconds(2820), now, "", null, listOf(exercise))
        val summary = summarizeWorkout(s, now.plusSeconds(3600))
        assertEquals(2820L, summary.elapsedSeconds)
        assertEquals(1, summary.exercises)
        assertEquals(1, summary.completedSets)
        assertEquals(1, summary.pendingSets)
        assertEquals(220.0, summary.volumeKg, 0.0)
    }
}
