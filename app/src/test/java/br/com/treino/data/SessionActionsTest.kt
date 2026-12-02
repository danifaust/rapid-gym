package br.com.treino.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.domain.model.*
import br.com.treino.importexport.BackupFixture
import br.com.treino.ui.TestSettings
import java.time.Clock
import java.util.UUID
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class SessionActionsTest {
    private lateinit var db: TreinoDatabase
    private lateinit var sessions: RoomSessionRepository
    private val clock = Clock.fixed(BackupFixture.at.plusSeconds(30), ZoneOffset.UTC)
    private lateinit var active: WorkoutSession
    @Before fun setup() = runBlocking<Unit> {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), TreinoDatabase::class.java).build()
        val maintenance = RoomDataMaintenance(db, TestSettings(), clock)
        maintenance.restore(maintenance.preview(BackupFixture.document()))
        sessions = RoomSessionRepository(db, clock)
        active = sessions.getSession(sessions.startSession(BackupFixture.id(2)))!!
    }
    @After fun close() { db.close() }
    @Test fun addingOnlyTodayAppendsBlankSetsWithoutChangingProgramHistoryOrRest() = runBlocking {
        val beforeProgram=RoomProgramRepository(db).getProgram(BackupFixture.id(1))
        val history=sessions.getSession(BackupFixture.id(12))
        val first=active.exercises.first().sets.first()
        sessions.updateSet(first.id,10.0,10,null);sessions.completeSet(first.id)
        val before=sessions.getSession(active.id)!!
        val id=sessions.addExercise(active.id,BackupFixture.id(5),SessionExerciseAddition(2,SetPrescription(minDurationSeconds=30,maxDurationSeconds=30),15),false)
        val changed=sessions.getSession(active.id)!!
        assertEquals(before.exercises,changed.exercises.dropLast(1));assertEquals(before.restEndsAt,changed.restEndsAt)
        val added=changed.exercises.last();assertEquals(id,added.id);assertTrue(added.isTemporary);assertNull(added.sourceTemplateId)
        assertEquals(2,added.sets.size);assertTrue(added.sets.all { it.status==SetStatus.PENDING && it.durationSeconds==null && it.weightKg==null })
        assertEquals(beforeProgram,RoomProgramRepository(db).getProgram(BackupFixture.id(1)))
        assertEquals(history,sessions.getSession(BackupFixture.id(12)))
    }
    @Test fun addingPermanentlyIsAtomicAndAppearsInTheNextWorkout() = runBlocking {
        val addition=SessionExerciseAddition(3,SetPrescription(minReps=8,maxReps=12),45)
        val added=sessions.addExercise(active.id,BackupFixture.id(5),addition,true)
        val block=sessions.getSession(active.id)!!.exercises.last()
        assertEquals(added,block.id);assertFalse(block.isTemporary);assertNotNull(block.sourceTemplateId)
        val template=RoomProgramRepository(db).getProgram(BackupFixture.id(1))!!.workouts.single().exercises.last()
        assertEquals(block.sourceTemplateId,template.id);assertEquals(3,template.sets.size);assertEquals(45,template.restSeconds)
        sessions.finishSession(active.id)
        val next=sessions.getSession(sessions.startSession(BackupFixture.id(2)))!!
        assertEquals(block.exerciseId,next.exercises.last().exerciseId)
        val before=sessions.getSession(next.id)
        try { sessions.addExercise(next.id,BackupFixture.id(5),addition.copy(sets=0),true);fail() } catch(_:IllegalArgumentException) {}
        assertEquals(before,sessions.getSession(next.id))
        try { sessions.addExercise(active.id,BackupFixture.id(5),addition,true);fail() } catch(_:IllegalStateException) {}
    }
    @Test fun replacingOnlyTodayPreservesRecordedSetsRestTemplatesAndHistory() = runBlocking {
        val template = RoomProgramRepository(db).getProgram(BackupFixture.id(1))
        val history = sessions.getSession(BackupFixture.id(12))
        val e = active.exercises.first()
        sessions.updateSet(e.sets.first().id, 15.0, 10, null)
        sessions.completeSet(e.sets.first().id)
        val before = sessions.getSession(active.id)!!
        sessions.replaceExercise(e.id, BackupFixture.id(5), false)
        val changed = sessions.getSession(active.id)!!
        val original = changed.exercises.first()
        val replacement = changed.exercises[1]
        assertEquals(e.exerciseId, original.exerciseId)
        assertEquals(before.exercises.first().sets.first(), original.sets.single())
        assertTrue(original.recordedBeforeReplacement)
        assertEquals("Esteira", replacement.exerciseNameSnapshot)
        assertTrue(replacement.isTemporary)
        assertEquals(e.sets.drop(1).map { it.prescriptionSnapshot }, replacement.sets.map { it.prescriptionSnapshot })
        assertTrue(replacement.sets.all { it.status == SetStatus.PENDING && it.weightKg == null && it.reps == null && it.completedAt == null })
        assertEquals(before.restEndsAt, changed.restEndsAt)
        assertEquals(template, RoomProgramRepository(db).getProgram(BackupFixture.id(1)))
        assertEquals(history, sessions.getSession(BackupFixture.id(12)))
    }
    @Test fun replacingTodayAndTheProgramChangesPendingWorkButNeverFinishedSnapshots() = runBlocking {
        val history = sessions.getSession(BackupFixture.id(12))
        sessions.replaceExercise(active.exercises.first().id, BackupFixture.id(5), true)
        val changed = sessions.getSession(active.id)!!
        assertEquals(BackupFixture.id(5), changed.exercises.first().exerciseId)
        assertFalse(changed.exercises.first().isTemporary)
        assertTrue(changed.exercises.first().sets.all { it.weightKg == null && it.reps == null })
        assertEquals(history, sessions.getSession(BackupFixture.id(12)))
        val program = RoomProgramRepository(db).getProgram(BackupFixture.id(1))!!
        assertEquals(BackupFixture.id(5), program.workouts.single().exercises.first().exerciseId)
        assertEquals(clock.instant(), program.updatedAt)
        sessions.finishSession(active.id)
        val next = sessions.getSession(sessions.startSession(BackupFixture.id(2)))!!
        assertEquals("Esteira", next.exercises.first().exerciseNameSnapshot)
    }
    @Test fun sessionNotesAreKeptByFinishAndDoNotEditTheProgramOrOldHistory() = runBlocking {
        val template = RoomProgramRepository(db).getProgram(BackupFixture.id(1))
        val history = sessions.getSession(BackupFixture.id(12))
        sessions.updateSessionNotes(active.id, "Treino da tarde")
        sessions.updateExerciseNotes(active.exercises.first().id, "Banco na posição 3")
        sessions.finishSession(active.id)
        val finished = sessions.getSession(active.id)!!
        assertEquals("Treino da tarde", finished.notes)
        assertEquals("Banco na posição 3", finished.exercises.first().notes)
        assertEquals(template, RoomProgramRepository(db).getProgram(BackupFixture.id(1)))
        assertEquals(history, sessions.getSession(BackupFixture.id(12)))
    }
    @Test fun movingAndRemovingOnlyAffectsTheCurrentOrderedSnapshot() = runBlocking {
        val template = RoomProgramRepository(db).getProgram(BackupFixture.id(1))
        val originalSets = active.exercises.associate { it.id to it.sets }
        sessions.moveExercise(active.exercises.last().id, 0)
        val reordered = sessions.getSession(active.id)!!
        assertEquals(active.exercises.reversed().map { it.id }, reordered.exercises.map { it.id })
        reordered.exercises.forEach { assertEquals(originalSets[it.id], it.sets) }
        sessions.removeExercise(active.exercises.first().id)
        val remaining = sessions.getSession(active.id)!!.exercises.single()
        assertEquals(0, remaining.orderIndex)
        assertEquals(active.exercises.last().id, remaining.id)
        try { sessions.removeExercise(remaining.id); fail() } catch (_: IllegalArgumentException) { }
        assertEquals(template, RoomProgramRepository(db).getProgram(BackupFixture.id(1)))
    }
    @Test fun applyingAWholeOrderPreservesResultsNotesRestTemplatesAndHistory()=runBlocking {
        val template=RoomProgramRepository(db).getProgram(BackupFixture.id(1))
        val history=sessions.getSession(BackupFixture.id(12))
        val first=active.exercises.first().sets.first()
        sessions.updateSet(first.id,10.5,10,null);sessions.completeSet(first.id)
        sessions.updateExerciseNotes(active.exercises.first().id,"Apoio 3")
        sessions.addExercise(active.id,BackupFixture.id(5),SessionExerciseAddition(1,SetPrescription(minDurationSeconds=30,maxDurationSeconds=30),0),false)
        val before=sessions.getSession(active.id)!!
        val order=listOf(before.exercises[2].id,before.exercises[0].id,before.exercises[1].id)
        sessions.reorderExercises(active.id,order)
        val after=sessions.getSession(active.id)!!
        assertEquals(order,after.exercises.map {it.id})
        assertEquals(listOf(0,1,2),after.exercises.map {it.orderIndex})
        assertEquals(before.restEndsAt,after.restEndsAt)
        assertEquals(before.restExpiredAt,after.restExpiredAt)
        assertEquals(before.exercises.associate {it.id to it.copy(orderIndex=0)},after.exercises.associate {it.id to it.copy(orderIndex=0)})
        assertEquals(template,RoomProgramRepository(db).getProgram(BackupFixture.id(1)))
        assertEquals(history,sessions.getSession(BackupFixture.id(12)))
    }
    @Test fun staleMissingDuplicateAndForeignExerciseIdsCannotPartlyReorderASession()=runBlocking {
        val before=sessions.getSession(active.id)!!
        val ids=before.exercises.map {it.id}
        for(order in listOf(ids.dropLast(1),List(ids.size) {ids.first()},ids.dropLast(1)+UUID.randomUUID(),ids+UUID.randomUUID())) {
            try {sessions.reorderExercises(active.id,order);fail("Must reject stale membership")}
            catch(_: IllegalArgumentException) { }
            assertEquals(before,sessions.getSession(active.id))
        }
    }
    @Test fun finishedSessionsRejectAllSessionActions() = runBlocking {
        val history = sessions.getSession(BackupFixture.id(12))!!
        val e = history.exercises.first()
        val actions: List<suspend () -> Unit> = listOf({ sessions.updateSessionNotes(history.id, "bad") }, { sessions.updateExerciseNotes(e.id, "bad") },
            { sessions.replaceExercise(e.id, BackupFixture.id(5), false) }, { sessions.replaceExercise(e.id, BackupFixture.id(5), true) },
            { sessions.moveExercise(e.id, 1) }, { sessions.removeExercise(e.id) }, {sessions.reorderExercises(history.id,history.exercises.map {it.id})})
        actions.forEach { action -> try { action(); fail() } catch (_: IllegalStateException) { } }
        assertEquals(history, sessions.getSession(history.id))
    }
}
