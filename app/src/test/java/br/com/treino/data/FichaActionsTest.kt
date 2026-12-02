package br.com.treino.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.*
import br.com.treino.importexport.BackupFixture
import br.com.treino.importexport.backup.*
import br.com.treino.ui.TestSettings
import java.time.*
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class FichaActionsTest {
    private lateinit var db: TreinoDatabase
    private lateinit var sessions: RoomSessionRepository
    private lateinit var maintenance: RoomDataMaintenance
    private val clock = MovingClock(BackupFixture.at.plusSeconds(30))
    private lateinit var active: WorkoutSession
    @Before fun setup() = runBlocking<Unit> {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), TreinoDatabase::class.java).build()
        maintenance = RoomDataMaintenance(db, TestSettings(), clock)
        maintenance.restore(maintenance.preview(BackupFixture.document(active = true)))
        sessions = RoomSessionRepository(db, clock)
        active = sessions.getSession(BackupFixture.id(19))!!
    }
    @After fun close() { db.close() }

    @Test fun uncompleteAndUndoKeepTheOriginalRestAndCompletionTime() = runBlocking {
        val set = active.exercises.first().sets.first()
        sessions.completeSet(set.id)
        val before = sessions.getSession(active.id)!!
        val token = sessions.performUndoable(active.id, UndoableWorkoutAction.Uncomplete(set.id))
        val unmarked = sessions.getSession(active.id)!!
        assertEquals(before.restEndsAt, unmarked.restEndsAt)
        assertNull(unmarked.exercises.first().sets.first().completedAt)
        assertEquals(SetStatus.PENDING, unmarked.exercises.first().sets.first().status)
        assertTrue(sessions.undo(token))
        assertEquals(before, sessions.getSession(active.id))
        assertFalse(sessions.undo(token))
    }
    @Test fun replacementUndoRestoresOriginalIdsValuesAndFlagsWithoutOverwritingLaterNotesElsewhere() = runBlocking {
        val e = active.exercises.first()
        sessions.completeSet(e.sets.first().id)
        val before = sessions.getSession(active.id)!!
        val token = sessions.performUndoable(active.id, UndoableWorkoutAction.Replace(e.id, BackupFixture.id(5)))
        sessions.updateSessionNotes(active.id, "Later note must survive")
        assertTrue(sessions.undo(token))
        assertEquals(before.copy(notes = "Later note must survive"), sessions.getSession(active.id))
    }
    @Test fun editingTheReplacementBlocksUndoRatherThanLosingThoseNewValues() = runBlocking {
        val e = active.exercises.first()
        sessions.completeSet(e.sets.first().id)
        val token = sessions.performUndoable(active.id, UndoableWorkoutAction.Replace(e.id, BackupFixture.id(5)))
        val fresh = sessions.getSession(active.id)!!.exercises[1]
        sessions.editSet(fresh.sets.first().id, SetValueEdit.Weight(27.5))
        val afterEdit = sessions.getSession(active.id)
        assertFalse(sessions.undo(token))
        assertEquals(afterEdit, sessions.getSession(active.id))
    }
    @Test fun removingAnExtraCanBeUndoneWithItsResultsAndManualFlags() = runBlocking {
        val id = sessions.addSet(active.exercises.first().id)
        sessions.updateSet(id, 12.5, 8, null)
        val before = sessions.getSession(active.id)!!
        val token = sessions.performUndoable(active.id, UndoableWorkoutAction.RemoveExtra(id))
        assertFalse(sessions.getSession(active.id)!!.exercises.first().sets.any { it.id == id })
        assertTrue(sessions.undo(token))
        assertEquals(before, sessions.getSession(active.id))
    }
    @Test fun aNewExtraAtTheRemovedPositionIsNeverOverwrittenByUndo() = runBlocking {
        val id = sessions.addSet(active.exercises.first().id)
        val token = sessions.performUndoable(active.id, UndoableWorkoutAction.RemoveExtra(id))
        val next = sessions.addSet(active.exercises.first().id)
        sessions.editSet(next, SetValueEdit.Repetitions(13))
        val beforeUndo = sessions.getSession(active.id)
        assertFalse(sessions.undo(token))
        assertEquals(beforeUndo, sessions.getSession(active.id))
    }
    @Test fun discardDoesNotAdvanceTheProgramOrModifyPriorHistoryAndLateRestCannotAlert() = runBlocking {
        val program = RoomProgramRepository(db).getProgram(BackupFixture.id(1))!!
        val old = sessions.getSession(BackupFixture.id(12))!!
        val nextBefore = selectNextWorkout(program.workouts, listOf(old))
        val deadline = active.restEndsAt!!
        sessions.discardSession(active.id)
        assertNull(sessions.getSession(active.id))
        assertFalse(sessions.consumeRest(active.id, deadline))
        assertEquals(old, sessions.getSession(old.id))
        assertEquals(program, RoomProgramRepository(db).getProgram(program.id))
        assertEquals(nextBefore, selectNextWorkout(program.workouts, listOf(old)))
        assertNotEquals(active.id, sessions.startSession(program.workouts.first().id))
    }
    @Test fun expiredRestIsAcknowledgedOnceAndItsDeadlineSurvivesBackupAndReopening() = runBlocking {
        val deadline = active.restEndsAt!!
        clock.at = deadline.plusSeconds(12)
        assertTrue(sessions.consumeRest(active.id, deadline))
        assertFalse(sessions.consumeRest(active.id, deadline))
        val reloaded = RoomSessionRepository(db, clock).getSession(active.id)!!
        assertNull(reloaded.restEndsAt)
        assertEquals(deadline, reloaded.restExpiredAt)
        val document = BackupCodec.decode(BackupCodec.encode(maintenance.export()))
        assertEquals(deadline, document.sessions.first { it.id == active.id }.restExpiredAt)
        sessions.skipRest(active.id)
        assertNull(sessions.getSession(active.id)!!.restExpiredAt)
    }
    @Test fun adjustmentStepAndTemporaryReplacementMetadataRoundTripThroughFullBackup() = runBlocking {
        val e = active.exercises.first()
        val key = "${e.exerciseId}:WEIGHT:KG"
        sessions.saveAdjustmentStep(key, 2.5)
        sessions.replaceExercise(e.id, BackupFixture.id(5), false)
        val b = BackupCodec.decode(BackupCodec.encode(maintenance.export()))
        assertEquals(2.5, b.adjustmentSteps[key]!!, 0.0)
        assertTrue(b.sessions.first { it.id == active.id }.exercises.any { it.temporary })
        sessions.discardSession(active.id)
        maintenance.restore(maintenance.preview(b))
        assertEquals(2.5, db.sessions().getSteps().single().amount, 0.0)
        assertTrue(sessions.getSession(active.id)!!.exercises.any { it.isTemporary })
    }
    @Test fun legacyVersionOneBackupStillRestoresWithNewFieldsDefaulted() = runBlocking {
        sessions.discardSession(active.id)
        val original = BackupFixture.document()
        val json = Json.parseToJsonElement(BackupCodec.encode(original)).jsonObject.toMutableMap()
        json["schema_version"] = JsonPrimitive(1)
        json.remove("adjustmentSteps")
        json["sessions"] = JsonArray(json.getValue("sessions").jsonArray.map { row -> JsonObject(row.jsonObject.toMutableMap().apply {
            remove("restExpiredAt")
            put("exercises", JsonArray(getValue("exercises").jsonArray.map { JsonObject(it.jsonObject.toMutableMap().apply { remove("temporary"); remove("recordedBeforeReplacement") }) }))
        }) })
        val legacy = BackupCodec.decode(JsonObject(json).toString())
        maintenance.restore(maintenance.preview(legacy))
        assertEquals(original.sessions.single().model(), sessions.getSession(original.sessions.single().id))
        assertTrue(db.sessions().getSteps().isEmpty())
    }
    @Test fun warmupDoesNotAffectWorkingTotalsOrCopyAndBodyweightRemainsValid() = runBlocking {
        val history = sessions.getSession(BackupFixture.id(12))!!
        val all = history.exercises.flatMap { it.sets }
        val expected = all.filter { it.setType == SetType.WORKING && it.status == SetStatus.COMPLETED }
        assertEquals(expected.size, summarizeWorkout(history, clock.instant()).completedSets)
        assertEquals(expected.sumOf { (it.weightKg ?: 0.0) * (it.reps ?: 0) }, summarizeWorkout(history, clock.instant()).volumeKg, 0.0)
        val set = active.exercises.first().sets.first()
        sessions.uncompleteSet(set.id)
        sessions.editSet(set.id, SetValueEdit.Weight(null))
        sessions.editSet(set.id, SetValueEdit.Repetitions(10))
        sessions.completeSet(set.id)
        assertNull(sessions.getSession(active.id)!!.exercises.first().sets.first().weightKg)
    }
    @Test fun undoRestoresOrderingWhileKeepingLaterResultsInAFollowingSet() = runBlocking {
        val first = sessions.addSet(active.exercises.first().id)
        val following = sessions.addSet(active.exercises.first().id)
        val token = sessions.performUndoable(active.id, UndoableWorkoutAction.RemoveExtra(first))
        sessions.editSet(following, SetValueEdit.Weight(31.5))
        assertTrue(sessions.undo(token))
        val rows = sessions.getSession(active.id)!!.exercises.first().sets
        assertEquals(rows.indices.toList(), rows.map { it.orderIndex })
        assertEquals(31.5, rows.first { it.id == following }.weightKg!!, 0.0)
        assertTrue(rows.any { it.id == first })
    }
    @Test fun warmupsNeverPropagateIntoWorkingSetsAndWorkingValuesStillRepeatForward() = runBlocking {
        sessions.discardSession(active.id)
        val programs = RoomProgramRepository(db)
        val p = programs.getProgram(BackupFixture.id(1))!!
        val workout = p.workouts.single()
        val e = workout.exercises.first()
        programs.saveProgram(p.copy(workouts = listOf(workout.copy(exercises = listOf(e.copy(sets = e.sets.mapIndexed { index, set ->
            set.copy(setType = if (index == 0) SetType.WARMUP else SetType.WORKING)
        })) + workout.exercises.drop(1)))))
        val id = sessions.startSession(workout.id)
        val rows = sessions.getSession(id)!!.exercises.first().sets
        sessions.updateSet(rows[0].id, 5.0, 12, null)
        assertTrue(sessions.getSession(id)!!.exercises.first().sets.drop(1).all { it.weightKg == null && it.reps == null })
        sessions.updateSet(rows[1].id, 15.0, 8, null)
        val updated = sessions.getSession(id)!!.exercises.first().sets
        assertEquals(5.0, updated[0].weightKg!!, 0.0)
        assertEquals(listOf(15.0, 15.0), updated.drop(1).map { it.weightKg })
        sessions.completeSet(rows[0].id)
        assertEquals(0, summarizeWorkout(sessions.getSession(id)!!, clock.instant()).completedSets)
        sessions.completeSet(rows[1].id)
        assertEquals(120.0, summarizeWorkout(sessions.getSession(id)!!, clock.instant()).volumeKg, 0.0)
    }
    private class MovingClock(var at: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(at, zone)
        override fun instant(): Instant = at
    }
}
