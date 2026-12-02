package br.com.treino.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.domain.model.*
import br.com.treino.importexport.importer.*
import java.time.*
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class RepositoryTest {
    private lateinit var context: Context
    private lateinit var db: TreinoDatabase
    private lateinit var programs: RoomProgramRepository
    private lateinit var exercises: RoomExerciseRepository
    private lateinit var sessions: RoomSessionRepository
    private val clock = MutableClock(Instant.parse("2026-11-10T12:00:00Z"))
    private lateinit var exercise: Exercise
    private lateinit var program: Program
    private val workout get() = program.workouts.single()

    @Before fun setup() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TreinoDatabase::class.java).build()
        bindRepositories()
        exercise = Exercise(UUID.randomUUID(), "Supino 30° Bilateral", "ignored", "dumbbell", "", true,
            clock.instant(), clock.instant())
        exercises.saveExercise(exercise)
        val pid = UUID.randomUUID()
        val wid = UUID.randomUUID()
        val eid = UUID.randomUUID()
        val sets = (0..2).map { SetTemplate(UUID.randomUUID(), eid, it,
            prescription = SetPrescription(minReps = 6, maxReps = 10)) }
        val template = WorkoutExerciseTemplate(eid, wid, exercise.id, 0, restSeconds = 60, sets = sets)
        program = Program(pid, "Treino ABC", "", clock.instant(), clock.instant(),
            listOf(WorkoutTemplate(wid, pid, "Treino B", 0, listOf(template))))
        programs.saveProgram(program)
    }

    @After fun close() { db.close() }

    private fun bindRepositories() {
        programs = RoomProgramRepository(db)
        exercises = RoomExerciseRepository(db)
        sessions = RoomSessionRepository(db, clock)
    }

    @Test fun createsProgramWithOrderedNestedPrescriptionsAndAliases() = runBlocking {
        assertEquals(program, programs.getProgram(program.id))
        assertEquals(listOf(program), programs.observePrograms().first())
        val alias = ExerciseAlias(UUID.randomUUID(), exercise.id, " Incline  Press ", "ignored")
        exercises.saveExercise(exercise.copy(aliases = listOf(alias)))
        val saved = exercises.getExercise(exercise.id)!!
        assertEquals("supino 30° bilateral", saved.normalizedName)
        assertEquals("incline press", saved.aliases.single().normalizedAlias)
        assertEquals(alias.alias, saved.aliases.single().alias)
    }

    @Test fun startsPendingSessionAndPersistsSetAndRestDeadline() = runBlocking {
        val id = sessions.startSession(workout.id)
        val session = sessions.getSession(id)!!
        assertEquals("Treino B", session.workoutNameSnapshot)
        assertEquals("Supino 30° Bilateral", session.exercises.single().exerciseNameSnapshot)
        assertTrue(session.exercises.single().sets.all { it.status == SetStatus.PENDING && it.weightKg == null })
        val set = session.exercises.single().sets.first()
        sessions.updateSet(set.id, 22.0, 10, null)
        sessions.completeSet(set.id)
        val saved = sessions.getSession(id)!!
        assertEquals(SetStatus.COMPLETED, saved.exercises.single().sets.first().status)
        assertEquals(clock.instant(), saved.exercises.single().sets.first().completedAt)
        assertEquals(clock.instant().plusSeconds(60), saved.restEndsAt)
        assertEquals(id, sessions.observeActiveSession().first()!!.id)
        assertEquals(program, programs.getProgram(program.id))
    }

    @Test fun concurrentStartsCreateOnlyOneActiveSession() = runBlocking {
        val ids = (1..4).map { async { sessions.startSession(workout.id) } }.awaitAll()
        assertEquals(1, ids.distinct().size)
        assertEquals(1, sessions.observeSessions().first().size)
    }

    @Test fun finishingDoesNotMutateTemplateAndLocksHistory() = runBlocking {
        val id = sessions.startSession(workout.id)
        val set = sessions.getSession(id)!!.exercises.single().sets.first()
        sessions.updateSet(set.id, 22.0, 10, null)
        sessions.completeSet(set.id)
        clock.current = clock.current.plusSeconds(120)
        sessions.finishSession(id, "Session note")
        val finished = sessions.getSession(id)!!
        assertEquals(clock.instant(), finished.finishedAt)
        assertEquals("Session note", finished.notes)
        assertNull(finished.restEndsAt)
        assertNull(sessions.observeActiveSession().first())
        assertEquals(listOf(SetStatus.COMPLETED, SetStatus.SKIPPED, SetStatus.SKIPPED),
            finished.exercises.single().sets.map { it.status })
        assertEquals(program, programs.getProgram(program.id))
        assertFails<IllegalStateException> { sessions.updateSet(set.id, 40.0, 12, null) }
        clock.current = clock.current.plusSeconds(30)
        sessions.finishSession(id, "Must not overwrite")
        assertEquals(finished, sessions.getSession(id))
    }

    @Test fun renamingExercisePreservesHistoricalSnapshots() = runBlocking {
        val id = sessions.startSession(workout.id)
        sessions.finishSession(id)
        val before = sessions.getSession(id)
        exercises.saveExercise(exercise.copy(displayName = "Supino Inclinado Halteres", equipment = "other"))
        assertEquals(before, sessions.getSession(id))
        val next = sessions.getSession(sessions.startSession(workout.id))!!
        assertEquals("Supino Inclinado Halteres", next.exercises.single().exerciseNameSnapshot)
    }

    @Test fun editingTemplatePreservesSessionPrescriptionsAndRest() = runBlocking {
        val id = sessions.startSession(workout.id)
        sessions.finishSession(id)
        val before = sessions.getSession(id)
        val changed = workout.exercises.single().let { e -> e.copy(restSeconds = 120,
            sets = e.sets.map { it.copy(prescription = SetPrescription(targetReps = 15)) }) }
        programs.saveProgram(program.copy(workouts = listOf(workout.copy(name = "Renamed", exercises = listOf(changed)))))
        assertEquals(before, sessions.getSession(id))
        assertEquals(60, before!!.exercises.single().restSecondsSnapshot)
        assertEquals(6, before.exercises.single().sets.first().prescriptionSnapshot.minReps)
    }

    @Test fun deletingTemplateKeepsIndependentSessionTree() = runBlocking {
        val id = sessions.startSession(workout.id)
        sessions.finishSession(id)
        programs.deleteProgram(program.id)
        assertNull(programs.getProgram(program.id))
        val saved = sessions.getSession(id)!!
        assertNull(saved.workoutTemplateId)
        assertNull(saved.exercises.single().sourceTemplateId)
        assertEquals("Treino B", saved.workoutNameSnapshot)
        assertEquals(3, saved.exercises.single().sets.size)
    }

    @Test fun prefillCopiesCompletedValuesButNotCompletionState() = runBlocking {
        val id = sessions.startSession(workout.id)
        val first = sessions.getSession(id)!!.exercises.single().sets.first()
        sessions.updateSet(first.id, 22.0, 9, null)
        sessions.completeSet(first.id)
        sessions.finishSession(id)
        clock.current = clock.current.plusSeconds(600)
        val next = sessions.getSession(sessions.startSession(workout.id))!!.exercises.single().sets
        assertEquals(22.0, next.first().weightKg!!, 0.0)
        assertEquals(9, next.first().reps)
        assertTrue(next.all { it.status == SetStatus.PENDING && it.completedAt == null })
        assertNull(next[1].weightKg)
    }

    @Test fun completedSetIsIdempotentAndArbitraryOrderIsAllowed() = runBlocking {
        val id = sessions.startSession(workout.id)
        val sets = sessions.getSession(id)!!.exercises.single().sets
        sessions.updateSet(sets.last().id, 20.0, 8, null)
        sessions.completeSet(sets.last().id)
        val deadline = sessions.getSession(id)!!.restEndsAt
        clock.current = clock.current.plusSeconds(30)
        sessions.completeSet(sets.last().id)
        assertEquals(deadline, sessions.getSession(id)!!.restEndsAt)
        sessions.updateSet(sets.first().id, 20.0, 10, null)
        sessions.completeSet(sets.first().id)
        val saved = sessions.getSession(id)!!.exercises.single().sets
        assertTrue(saved.last().completedAt!! < saved.first().completedAt)
        assertEquals(listOf(0, 1, 2), saved.map { it.orderIndex })
    }

    @Test fun invalidForeignKeyRollsBackEntireProgramEdit() = runBlocking {
        val invalid = workout.exercises.single().copy(exerciseId = UUID.randomUUID())
        assertFails<android.database.sqlite.SQLiteConstraintException> {
            programs.saveProgram(program.copy(name = "Must roll back",
                workouts = listOf(workout.copy(exercises = listOf(invalid)))))
        }
        assertEquals(program, programs.getProgram(program.id))
    }

    @Test fun reorderPreservesSourceReferencesAndStableIds() = runBlocking {
        val original = workout.exercises.single()
        val secondId = UUID.randomUUID()
        val second = original.copy(id = secondId, orderIndex = 1,
            sets = original.sets.map { it.copy(id = UUID.randomUUID(), workoutExerciseTemplateId = secondId) })
        val expanded = program.copy(workouts = listOf(workout.copy(exercises = listOf(original, second))))
        programs.saveProgram(expanded)
        val id = sessions.startSession(workout.id)
        val swapped = expanded.copy(workouts = listOf(workout.copy(exercises =
            listOf(second.copy(orderIndex = 0), original.copy(orderIndex = 1)))))
        programs.saveProgram(swapped)
        assertEquals(listOf(second.id, original.id), programs.getProgram(program.id)!!.workouts.single().exercises.map { it.id })
        assertEquals(listOf(original.id, second.id), sessions.getSession(id)!!.exercises.map { it.sourceTemplateId })
    }

    @Test fun invalidValuesCannotBePersisted() = runBlocking {
        val id = sessions.startSession(workout.id)
        val set = sessions.getSession(id)!!.exercises.single().sets.first()
        assertFails<IllegalArgumentException> { sessions.completeSet(set.id) }
        listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0).forEach { weight ->
            assertFails<IllegalArgumentException> { sessions.updateSet(set.id, weight, 10, null) }
        }
        assertFails<IllegalArgumentException> { sessions.updateSet(set.id, 10.0, -1, null) }
        assertFails<IllegalArgumentException> { sessions.updateSet(set.id, 10.0, 10, 60) }
        assertEquals(SetStatus.PENDING, sessions.getSession(id)!!.exercises.single().sets.first().status)
    }

    @Test fun cannotStealAnotherProgramsTemplateOrStartParallelWorkout() = runBlocking {
        val otherId = UUID.randomUUID()
        val stolen = program.copy(id = otherId,
            workouts = listOf(workout.copy(programId = otherId)))
        assertFails<IllegalArgumentException> { programs.saveProgram(stolen) }
        assertNull(programs.getProgram(otherId))
        assertEquals(program, programs.getProgram(program.id))

        val newWorkoutId = UUID.randomUUID()
        val originalExercise = workout.exercises.single()
        val newExerciseId = UUID.randomUUID()
        val newExercise = originalExercise.copy(id = newExerciseId, workoutTemplateId = newWorkoutId,
            sets = originalExercise.sets.map { it.copy(id = UUID.randomUUID(), workoutExerciseTemplateId = newExerciseId) })
        val second = workout.copy(id = newWorkoutId, orderIndex = 1, exercises = listOf(newExercise))
        programs.saveProgram(program.copy(workouts = listOf(workout, second)))
        val active = sessions.startSession(workout.id)
        assertFails<IllegalStateException> { sessions.startSession(second.id) }
        assertEquals(active, sessions.observeActiveSession().first()!!.id)
    }

    @Test fun rejectedOrderingLeavesPersistedProgramUnchanged() = runBlocking {
        val e = workout.exercises.single()
        val invalid = e.copy(sets = e.sets.map { it.copy(orderIndex = 0) })
        assertFails<IllegalArgumentException> {
            programs.saveProgram(program.copy(workouts = listOf(workout.copy(exercises = listOf(invalid)))))
        }
        assertEquals(program, programs.getProgram(program.id))
    }

    @Test fun durationSetsPersistAndCompleteWithoutWeightOrReps() = runBlocking {
        val e = workout.exercises.single()
        val timed = e.copy(sets = listOf(e.sets.first().copy(
            prescription = SetPrescription(minDurationSeconds = 480, maxDurationSeconds = 720))))
        programs.saveProgram(program.copy(workouts = listOf(workout.copy(exercises = listOf(timed)))))
        val id = sessions.startSession(workout.id)
        val set = sessions.getSession(id)!!.exercises.single().sets.single()
        assertFails<IllegalArgumentException> { sessions.updateSet(set.id, 10.0, 5, 600) }
        sessions.updateSet(set.id, null, null, 600)
        sessions.completeSet(set.id)
        assertEquals(600, sessions.getSession(id)!!.exercises.single().sets.single().durationSeconds)
    }

    @Test fun diskReopenRecoversActiveValuesAndAbsoluteTimerDeadline() = runBlocking {
        db.close()
        val name = "recovery-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, TreinoDatabase::class.java, name).build()
        try {
            db = open()
            bindRepositories()
            exercises.saveExercise(exercise)
            programs.saveProgram(program)
            val id = sessions.startSession(workout.id)
            val set = sessions.getSession(id)!!.exercises.single().sets.first()
            sessions.updateSet(set.id, 24.0, 8, null)
            sessions.completeSet(set.id)
            val expected = sessions.getSession(id)
            db.close()
            db = open()
            bindRepositories()
            assertEquals(expected, sessions.observeActiveSession().first())
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    private fun importJson() = """{"schema_version":1,"type":"program","program":{"name":"Imported","workouts":[
        {"name":"A","exercises":[{"exercise":{"name":"Agachamento livre","equipment":"barbell","aliases":["Squat"]},
        "prescription":{"sets":3,"reps":{"min":6,"max":10},"rest_seconds":60}}]}]}}"""

    @Test fun importPreviewDoesNotPersistAndConfirmationCreatesTheWholeTree() = runBlocking {
        val catalog = exercises.observeExercises().first()
        val plan = planProgramImport(ProgramParser().parse(importJson()), catalog)
        assertEquals(listOf(program), programs.observePrograms().first())
        assertEquals(catalog, exercises.observeExercises().first())
        val result = plan.materialize(plan.defaultChoices)
        programs.importProgram(result.program, result.newExercises, result.expectedCatalog)
        assertEquals(result.program, programs.getProgram(result.program.id))
        val imported = exercises.getExercise(result.newExercises.single().id)!!
        assertEquals("Agachamento livre", imported.displayName)
        assertEquals("Squat", imported.aliases.single().alias)
        assertEquals(2, programs.observePrograms().first().size)
    }

    @Test fun failedImportRollsBackNewExercisesAliasesAndProgramTogether() = runBlocking {
        val catalog = exercises.observeExercises().first()
        val plan = planProgramImport(ProgramParser().parse(importJson()), catalog)
        val result = plan.materialize(plan.defaultChoices)
        val w = result.program.workouts.single()
        val invalid = result.program.copy(workouts = listOf(w.copy(exercises = listOf(w.exercises.single().copy(exerciseId = UUID.randomUUID())))))
        assertFails<android.database.sqlite.SQLiteConstraintException> {
            programs.importProgram(invalid, result.newExercises, result.expectedCatalog)
        }
        assertEquals(listOf(program), programs.observePrograms().first())
        assertEquals(catalog, exercises.observeExercises().first())
    }

    @Test fun staleImportPreviewIsRejectedWithoutPartialWrites() = runBlocking {
        val plan = planProgramImport(ProgramParser().parse(importJson()), exercises.observeExercises().first())
        val result = plan.materialize(plan.defaultChoices)
        exercises.saveExercise(exercise.copy(displayName = "Renamed"))
        assertFails<IllegalStateException> { programs.importProgram(result.program, result.newExercises, result.expectedCatalog) }
        assertNull(programs.getProgram(result.program.id))
        assertEquals(1, exercises.observeExercises().first().size)
        assertEquals("Renamed", exercises.getExercise(exercise.id)!!.displayName)
    }

    @Test fun addingCableAndSeatedVariantsKeepsActiveWorkoutHistoryAndLocalChanges() = runBlocking {
        val seeds = builtInExercises()
        exercises.ensureBuiltIns(seeds.take(101))
        val original = exercises.getExercise(seeds.first().id)!!
        exercises.saveExercise(original.copy(displayName = "Meu pulley", notes = "Regulagem 3"))
        val finishedId = sessions.startSession(workout.id)
        sessions.finishSession(finishedId)
        val activeId = sessions.startSession(workout.id)
        val set = sessions.getSession(activeId)!!.exercises.single().sets.first()
        sessions.updateSet(set.id, 10.0, 10, null); sessions.completeSet(set.id)
        val history = sessions.getSession(finishedId)
        val active = sessions.getSession(activeId)
        exercises.ensureBuiltIns(seeds); exercises.ensureBuiltIns(seeds)
        assertEquals(104, exercises.observeExercises().first().size)
        assertEquals("Meu pulley", exercises.getExercise(original.id)!!.displayName)
        assertEquals("Regulagem 3", exercises.getExercise(original.id)!!.notes)
        assertEquals(active, sessions.getSession(activeId))
        assertEquals(history, sessions.getSession(finishedId))
        assertEquals(program, programs.getProgram(program.id))
    }

    @Test fun builtInCatalogIsIdempotentAndNeverOverwritesUserEdits() = runBlocking {
        val builtIns = builtInExercises()
        exercises.ensureBuiltIns(builtIns)
        val original = exercises.getExercise(builtIns.first().id)!!
        exercises.saveExercise(original.copy(displayName = "My pulley", notes = "My notes"))
        exercises.ensureBuiltIns(builtIns)
        assertEquals(builtIns.size + 1, exercises.observeExercises().first().size)
        assertEquals("My pulley", exercises.getExercise(original.id)!!.displayName)
        assertEquals("My notes", exercises.getExercise(original.id)!!.notes)
        assertFalse(exercises.getExercise(original.id)!!.isCustom)
    }

    @Test fun workoutReorderPreservesIdsAndHistoricalSession() = runBlocking {
        val id = sessions.startSession(workout.id)
        sessions.finishSession(id)
        val before = sessions.getSession(id)
        val second = WorkoutTemplate(UUID.randomUUID(), program.id, "Treino A", 1, emptyList())
        programs.saveProgram(program.copy(workouts = listOf(workout, second)))
        programs.saveProgram(program.copy(workouts = listOf(second.copy(orderIndex = 0), workout.copy(orderIndex = 1))))
        assertEquals(listOf(second.id, workout.id), programs.getProgram(program.id)!!.workouts.map { it.id })
        assertEquals(before, sessions.getSession(id))
    }

    private suspend inline fun <reified T : Throwable> assertFails(block: suspend () -> Unit) {
        val error = runCatching { block() }.exceptionOrNull()
        assertTrue("Expected ${T::class.java.name}, got $error", error is T)
    }

    @Test fun firstSetValuesRepeatIntoUntouchedPendingSetsImmediately() = runBlocking {
        val id = sessions.startSession(workout.id)
        val first = sessions.getSession(id)!!.exercises.single().sets.first()
        sessions.editSet(first.id, SetValueEdit.Weight(10.0))
        sessions.editSet(first.id, SetValueEdit.Repetitions(10))
        val sets = sessions.getSession(id)!!.exercises.single().sets
        assertTrue(sets.all { it.weightKg == 10.0 && it.reps == 10 })
        assertTrue(sets.all { it.status == SetStatus.PENDING && it.completedAt == null })
        assertNull(sessions.getSession(id)!!.restEndsAt)
        assertEquals(program, programs.getProgram(program.id))
    }

    @Test fun manualOverridesAndExplicitClearsBecomeTheNextSourcePerField() = runBlocking {
        val id = sessions.startSession(workout.id)
        val sets = sessions.getSession(id)!!.exercises.single().sets
        sessions.editSet(sets[0].id, SetValueEdit.Weight(10.0))
        sessions.editSet(sets[0].id, SetValueEdit.Repetitions(10))
        sessions.editSet(sets[1].id, SetValueEdit.Weight(12.0))
        sessions.editSet(sets[1].id, SetValueEdit.Repetitions(null))
        sessions.editSet(sets[0].id, SetValueEdit.Weight(15.0))
        sessions.editSet(sets[0].id, SetValueEdit.Repetitions(8))
        val after = sessions.getSession(id)!!.exercises.single().sets
        assertEquals(listOf(15.0, 12.0, 12.0), after.map { it.weightKg })
        assertEquals(listOf(8, null, null), after.map { it.reps })
    }

    @Test fun completedLaterSetsStayUnchangedAndSupplyTheirOwnFollowingSuggestions() = runBlocking {
        val id = sessions.startSession(workout.id)
        val sets = sessions.getSession(id)!!.exercises.single().sets
        sessions.updateSet(sets[1].id, 12.0, 9, null)
        sessions.completeSet(sets[1].id)
        val completed = sessions.getSession(id)!!.exercises.single().sets[1]
        sessions.updateSet(sets[0].id, 10.0, 10, null)
        sessions.completeSet(sets[0].id)
        val after = sessions.getSession(id)!!.exercises.single().sets
        assertEquals(completed, after[1])
        assertEquals(12.0, after[2].weightKg!!, 0.0)
        assertEquals(9, after[2].reps)
        assertEquals(SetStatus.PENDING, after[2].status)
    }

    @Test fun confirmingAnUneditedHistorySuggestionRepeatsItIntoFollowingSets() = runBlocking {
        val firstId = sessions.startSession(workout.id)
        val first = sessions.getSession(firstId)!!.exercises.single().sets.first()
        sessions.updateSet(first.id, 22.0, 10, null)
        sessions.completeSet(first.id)
        sessions.finishSession(firstId)
        val nextId = sessions.startSession(workout.id)
        val next = sessions.getSession(nextId)!!.exercises.single().sets
        assertNull(next[1].weightKg)
        sessions.completeSet(next.first().id)
        val after = sessions.getSession(nextId)!!.exercises.single().sets
        assertTrue(after.all { it.weightKg == 22.0 && it.reps == 10 })
        assertTrue(after.drop(1).all { it.status == SetStatus.PENDING })
    }

    @Test fun repetitionDoesNotCrossSetTypeOrPrescriptionBoundaries() = runBlocking {
        val original = workout.exercises.single()
        val types = original.copy(sets = original.sets.mapIndexed { i, s -> if (i == 0) s.copy(setType = SetType.WARMUP) else s })
        programs.saveProgram(program.copy(workouts = listOf(workout.copy(exercises = listOf(types)))))
        val id = sessions.startSession(workout.id)
        val sets = sessions.getSession(id)!!.exercises.single().sets
        sessions.updateSet(sets[0].id, 5.0, 10, null)
        assertNull(sessions.getSession(id)!!.exercises.single().sets[1].weightKg)
        sessions.finishSession(id)
        val different = original.copy(sets = original.sets.mapIndexed { i, s ->
            if (i == 1) s.copy(prescription = SetPrescription(targetReps = 12)) else s
        })
        programs.saveProgram(program.copy(workouts = listOf(workout.copy(exercises = listOf(different)))))
        val nextId = sessions.startSession(workout.id)
        val next = sessions.getSession(nextId)!!.exercises.single().sets
        sessions.updateSet(next[0].id, 10.0, 9, null)
        assertNull(sessions.getSession(nextId)!!.exercises.single().sets[1].weightKg)
        assertEquals(12, sessions.getSession(nextId)!!.exercises.single().sets[1].reps)
        assertNull(sessions.getSession(nextId)!!.exercises.single().sets[2].weightKg)
    }

    @Test fun durationAndNewlyAddedSuggestionsRepeatWithoutBeingCompleted() = runBlocking {
        val e = workout.exercises.single()
        val timed = e.copy(sets = e.sets.map { it.copy(prescription = SetPrescription(minDurationSeconds = 480, maxDurationSeconds = 720)) })
        programs.saveProgram(program.copy(workouts = listOf(workout.copy(exercises = listOf(timed)))))
        val id = sessions.startSession(workout.id)
        val exercise = sessions.getSession(id)!!.exercises.single()
        sessions.editSet(exercise.sets[0].id, SetValueEdit.Duration(600))
        sessions.addSet(exercise.id)
        sessions.editSet(exercise.sets[0].id, SetValueEdit.Duration(660))
        val after = sessions.getSession(id)!!.exercises.single().sets
        assertEquals(4, after.size)
        assertTrue(after.all { it.durationSeconds == 660 && it.status == SetStatus.PENDING && it.weightKg == null && it.reps == null })
    }

    @Test fun manualFieldProtectionSurvivesDatabaseReopen() = runBlocking {
        db.close()
        val name = "copy-recovery-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, TreinoDatabase::class.java, name).build()
        try {
            db = open(); bindRepositories()
            exercises.saveExercise(exercise); programs.saveProgram(program)
            val id = sessions.startSession(workout.id)
            val sets = sessions.getSession(id)!!.exercises.single().sets
            sessions.updateSet(sets[0].id, 10.0, 10, null)
            sessions.editSet(sets[1].id, SetValueEdit.Weight(12.0))
            sessions.editSet(sets[1].id, SetValueEdit.Repetitions(null))
            db.close()
            db = open(); bindRepositories()
            sessions.updateSet(sets[0].id, 15.0, 8, null)
            val after = sessions.getSession(id)!!.exercises.single().sets
            assertEquals(listOf(15.0, 12.0, 12.0), after.map { it.weightKg })
            assertEquals(listOf(8, null, null), after.map { it.reps })
        } finally { db.close(); context.deleteDatabase(name) }
    }

    @Test fun fieldEditsDoNotOverwriteOtherFieldsOrRestartCompletedRest() = runBlocking {
        val id = sessions.startSession(workout.id)
        val set = sessions.getSession(id)!!.exercises.single().sets.first()
        sessions.editSet(set.id, SetValueEdit.Weight(22.5))
        sessions.editSet(set.id, SetValueEdit.Repetitions(9))
        sessions.completeSet(set.id)
        val deadline = sessions.getSession(id)!!.restEndsAt
        sessions.editSet(set.id, SetValueEdit.Weight(23.5))
        val saved = sessions.getSession(id)!!.exercises.single().sets.first()
        assertEquals(23.5, saved.weightKg!!, 0.0)
        assertEquals(9, saved.reps)
        assertEquals(SetStatus.COMPLETED, saved.status)
        assertEquals(deadline, sessions.getSession(id)!!.restEndsAt)
    }

    @Test fun addingAndRemovingSessionSetsPreservesTemplateAndContiguousOrdering() = runBlocking {
        val id = sessions.startSession(workout.id)
        val exercise = sessions.getSession(id)!!.exercises.single()
        val last = exercise.sets.last()
        sessions.updateSet(last.id, 22.0, 8, null)
        val firstAdded = sessions.addSet(exercise.id)
        val secondAdded = sessions.addSet(exercise.id)
        val thirdAdded = sessions.addSet(exercise.id)
        val sets = sessions.getSession(id)!!.exercises.single().sets
        assertEquals(22.0, sets.last().weightKg!!, 0.0)
        assertEquals(8, sets.last().reps)
        assertTrue(sets.last().isAdded)
        assertEquals(SetStatus.PENDING, sets.last().status)
        sessions.removeAddedSet(firstAdded)
        val after = sessions.getSession(id)!!.exercises.single().sets
        assertEquals((0..4).toList(), after.map { it.orderIndex })
        assertEquals(listOf(secondAdded, thirdAdded), after.takeLast(2).map { it.id })
        assertFails<IllegalArgumentException> { sessions.removeAddedSet(last.id) }
        assertEquals(program, programs.getProgram(program.id))
    }

    @Test fun restAdjustSkipAndStaleAlarmAcknowledgementArePersisted() = runBlocking {
        val id = sessions.startSession(workout.id)
        val sets = sessions.getSession(id)!!.exercises.single().sets
        sessions.updateSet(sets[0].id, 22.0, 10, null)
        sessions.completeSet(sets[0].id)
        val first = sessions.getSession(id)!!.restEndsAt!!
        sessions.adjustRest(id, 30)
        assertEquals(first.plusSeconds(30), sessions.getSession(id)!!.restEndsAt)
        assertFalse(sessions.consumeRest(id, first))
        clock.current = clock.current.plusSeconds(90)
        assertFalse(sessions.consumeRest(id, first))
        assertTrue(sessions.consumeRest(id, first.plusSeconds(30)))
        assertFalse(sessions.consumeRest(id, first.plusSeconds(30)))
        assertNull(sessions.getSession(id)!!.restEndsAt)
        sessions.updateSet(sets[1].id, 22.0, 9, null)
        sessions.completeSet(sets[1].id)
        sessions.skipRest(id)
        assertNull(sessions.getSession(id)!!.restEndsAt)
    }

    @Test fun concurrentTimerConsumersCanOnlyClaimOnce() = runBlocking {
        val id = sessions.startSession(workout.id)
        val set = sessions.getSession(id)!!.exercises.single().sets.first()
        sessions.updateSet(set.id, null, 10, null)
        sessions.completeSet(set.id)
        val deadline = sessions.getSession(id)!!.restEndsAt!!
        clock.current = deadline
        val results = (1..4).map { async { sessions.consumeRest(id, deadline) } }.awaitAll()
        assertEquals(1, results.count { it })
    }

    @Test fun previousExerciseUsesSnapshotsAndExcludesTheCurrentSession() = runBlocking {
        val first = sessions.startSession(workout.id)
        val previous = sessions.getSession(first)!!.exercises.single()
        sessions.finishSession(first)
        exercises.saveExercise(exercise.copy(displayName = "Renamed"))
        val second = sessions.startSession(workout.id)
        assertEquals(previous.exerciseNameSnapshot, sessions.getPreviousExercise(exercise.id, second)!!.exerciseNameSnapshot)
        sessions.finishSession(second)
        assertEquals(previous.id, sessions.getPreviousExercise(exercise.id, second)!!.id)
    }

    private class MutableClock(var current: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(current, zone)
        override fun instant(): Instant = current
    }
}
