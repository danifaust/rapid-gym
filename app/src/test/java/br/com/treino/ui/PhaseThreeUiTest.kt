package br.com.treino.ui

import android.app.Application
import android.os.Looper
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import br.com.treino.ui.theme.TreinoTheme as MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.domain.model.*
import br.com.treino.domain.repository.*
import br.com.treino.domain.usecase.WorkoutCommandQueue
import br.com.treino.ui.home.HomeScreen
import br.com.treino.ui.workout.*
import java.time.*
import java.util.UUID
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "pt-rBR-w411dp-h891dp")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhaseThreeUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: TreinoDatabase
    private lateinit var programs: RoomProgramRepository
    private lateinit var sessions: RoomSessionRepository
    private lateinit var writer: WorkoutCommandQueue
    private lateinit var scope: CoroutineScope
    private val settings = TestSettings()
    private val store = ViewModelStore()
    private val clock = MutableClock(Instant.parse("2026-11-11T12:00:00Z"))
    private lateinit var program: Program

    @Before fun setup() = runBlocking<Unit> {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), TreinoDatabase::class.java).build()
        programs = RoomProgramRepository(db)
        sessions = RoomSessionRepository(db, clock)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        writer = WorkoutCommandQueue(scope)
        val catalog = RoomExerciseRepository(db)
        val programId = UUID.randomUUID()
        val workoutId = UUID.randomUUID()
        val templates = listOf("Supino", "Remada", "Esteira").mapIndexed { index, name ->
            val exerciseId = UUID.randomUUID()
            catalog.saveExercise(Exercise(exerciseId, name, name.lowercase(), if (index == 2) "treadmill" else "dumbbell", "", true, clock.instant(), clock.instant()))
            val templateId = UUID.randomUUID()
            val prescription = if (index == 2) SetPrescription(minDurationSeconds = 480, maxDurationSeconds = 720)
                else SetPrescription(minReps = 6, maxReps = 10)
            WorkoutExerciseTemplate(templateId, workoutId, exerciseId, index, restSeconds = if (index == 2) 0 else 60,
                sets = List(if (index == 0) 3 else 1) { SetTemplate(UUID.randomUUID(), templateId, it, prescription = prescription) })
        }
        program = Program(programId, "Programa teste", "", clock.instant(), clock.instant(),
            listOf(WorkoutTemplate(workoutId, programId, "Treino B", 0, templates)))
        programs.saveProgram(program)
    }

    @After fun close() = runBlocking<Unit> {
        store.clear()
        scope.coroutineContext.job.cancelAndJoin()
        db.close()
    }

    private fun model(id: UUID): WorkoutViewModel = WorkoutViewModel(id, sessions, settings,
        object : RestTimer {
            override fun sync(session: WorkoutSession?) {}
            override suspend fun expire(sessionId: UUID, deadline: Instant) { sessions.consumeRest(sessionId, deadline) }
        }, writer, clock).also { store.put("current", it) }

    @Test fun startsLogsOutOfOrderAdjustsRestAndFinishesWithoutChangingTemplate() {
        var activeId by mutableStateOf<UUID?>(null)
        compose.setContent { MaterialTheme {
            val id = activeId
            if (id == null) HomeScreen(programs, sessions, onSession = { activeId = it }, onPrograms = {}, onEdit = {})
            else {
                val vm = remember(id) { model(id) }
                WorkoutContent(vm, onBack = { activeId = null }, onFinished = { activeId = null })
            }
        } }
        awaitCondition { compose.onAllNodesWithTag("start_workout").fetchSemanticsNodes().size == 1 }
        compose.onNodeWithTag("start_workout").performClick()
        awaitCondition { activeId != null }
        val id = activeId!!
        val original = runBlocking { sessions.getSession(id)!! }
        awaitCondition { compose.onAllNodesWithTag("weight_${original.exercises.first().sets.first().id}").fetchSemanticsNodes().size == 1 }
        val row = original.exercises[1].sets.single()
        compose.onNodeWithTag("active_workout_list").performScrollToNode(hasTestTag("weight_${row.id}"))
        compose.onNodeWithTag("weight_${row.id}").performTextInput("22,5")
        compose.onNodeWithTag("reps_${row.id}").performTextInput("9")
        compose.onNodeWithTag("weight_${row.id}").performClick()
        compose.onNodeWithContentDescription("Alterar peso em +1 kg").performClick()
        compose.onNodeWithTag("complete_${row.id}").performClick()
        awaitCondition { runBlocking { sessions.getSession(id)!!.exercises[1].sets.single().status == SetStatus.COMPLETED } }
        assertEquals(23.5, runBlocking { sessions.getSession(id)!!.exercises[1].sets.single().weightKg!! }, 0.0)
        awaitCondition { compose.onAllNodesWithText("Descanso").fetchSemanticsNodes().size == 1 }
        compose.onNodeWithText("Descanso").assertExists()
        compose.onNodeWithText("+15s").performClick()
        awaitCondition { runBlocking { sessions.getSession(id)!!.restEndsAt == clock.instant().plusSeconds(75) } }
        compose.onNodeWithText("Pular").performClick()
        awaitCondition { runBlocking { sessions.getSession(id)!!.restEndsAt == null } }
        val timed = original.exercises[2].sets.single()
        compose.onNodeWithTag("active_workout_list").performScrollToNode(hasTestTag("duration_${timed.id}"))
        compose.onNodeWithTag("duration_${timed.id}").performClick()
        compose.onNodeWithTag("workout_duration_minutes").performTextInput("10")
        compose.onNodeWithTag("complete_${timed.id}").performClick()
        awaitCondition { runBlocking { sessions.getSession(id)!!.exercises[2].sets.single().status == SetStatus.COMPLETED } }
        compose.onNodeWithText("Finalizar").performClick()
        compose.onNodeWithText("Salvar treino").performClick()
        awaitCondition { activeId == null && runBlocking { sessions.getSession(id)?.finishedAt != null } }
        val finished = runBlocking { sessions.getSession(id)!! }
        assertTrue(finished.exercises.first().sets.all { it.status == SetStatus.SKIPPED })
        assertEquals(program, runBlocking { programs.getProgram(program.id) })
    }

    @Test fun bottomFinishOpensConfirmationAndSavesWhenAllSetsAreComplete() {
        val id = runBlocking {
            val sessionId = sessions.startSession(program.workouts.single().id)
            sessions.getSession(sessionId)!!.exercises.flatMap { it.sets }.forEach { set ->
                if (set.prescriptionSnapshot.minDurationSeconds != null) sessions.updateSet(set.id, null, null, 600)
                else sessions.updateSet(set.id, 10.0, 10, null)
                sessions.completeSet(set.id)
            }
            sessions.skipRest(sessionId)
            sessionId
        }
        val vm = model(id)
        compose.setContent { MaterialTheme { WorkoutContent(vm, {}, {}) } }
        awaitCondition { vm.state.value.session != null }
        compose.onNode(hasText("Finalizar") and hasAnyAncestor(hasTestTag("rest_bar")))
            .assertIsEnabled().performClick()
        assertNull(runBlocking { sessions.getSession(id)?.finishedAt })
        compose.onNodeWithText("Salvar treino").assertIsDisplayed().performClick()
        awaitCondition { vm.state.value.session?.finishedAt != null }
    }

    @Test fun completingTheLastSetScrollsToTheNextExerciseWithoutFocusingAField() {
        val session = runBlocking {
            val id = sessions.startSession(program.workouts.single().id)
            val active = sessions.getSession(id)!!
            val first = active.exercises.first()
            first.sets.forEach { sessions.updateSet(it.id, 10.0, 10, null) }
            first.sets.dropLast(1).forEach { sessions.completeSet(it.id) }
            repeat(8) {
                sessions.addExercise(id, active.exercises.last().exerciseId!!,
                    SessionExerciseAddition(1, SetPrescription(minDurationSeconds = 600, maxDurationSeconds = 600), 0), false)
            }
            active
        }
        val vm = model(session.id)
        compose.setContent { MaterialTheme { WorkoutContent(vm, {}, {}) } }
        awaitCondition { vm.state.value.session != null }
        val first = session.exercises.first()
        val next = session.exercises[1]
        val complete = compose.onNodeWithTag("complete_${first.sets.last().id}")
        compose.onNodeWithTag("active_workout_list").performScrollToNode(hasTestTag("complete_${first.sets.last().id}"))
        complete.performClick()
        awaitCondition { vm.state.value.session?.exercises?.first()?.sets?.all { it.status == SetStatus.COMPLETED } == true }
        compose.onNodeWithTag("exercise_title_${next.id}", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("exercise_title_${first.id}", useUnmergedTree = true).assertIsNotDisplayed()
        assertNull(vm.state.value.focused)
    }

    @Test fun recreatingTheScreenRestoresValuesCompletionAndRestDeadlineFromRoom() {
        val id = runBlocking { sessions.startSession(program.workouts.single().id) }
        var vm by mutableStateOf(model(id))
        compose.setContent { MaterialTheme { WorkoutContent(vm, onBack = {}, onFinished = {}) } }
        val set = runBlocking { sessions.getSession(id)!!.exercises.first().sets.first() }
        awaitCondition { compose.onAllNodesWithTag("weight_${set.id}").fetchSemanticsNodes().size == 1 }
        compose.onNodeWithTag("weight_${set.id}").performTextInput("22,5")
        compose.onNodeWithTag("reps_${set.id}").performTextInput("10")
        compose.onNodeWithTag("complete_${set.id}").performClick()
        awaitCondition { vm.state.value.pendingWrites == 0 && vm.state.value.session?.exercises?.first()?.sets?.first()?.status == SetStatus.COMPLETED }
        clock.current = clock.current.plusSeconds(20)
        compose.runOnIdle { vm = model(id) }
        awaitCondition { vm.state.value.session != null }
        compose.onNodeWithTag("weight_${set.id}").assertTextContains("22,5")
        compose.onNodeWithTag("reps_${set.id}").assertTextContains("10")
        compose.onNodeWithText("0:40").assertExists()
        assertEquals(SetStatus.COMPLETED, vm.state.value.session!!.exercises.first().sets.first().status)
    }

    @Test fun invalidDraftCannotCompleteAnOldStoredSuggestion() {
        val id = runBlocking { sessions.startSession(program.workouts.single().id) }
        val set = runBlocking { sessions.getSession(id)!!.exercises.first().sets.first() }
        runBlocking { sessions.updateSet(set.id, 22.0, 10, null) }
        val vm = model(id)
        compose.setContent { MaterialTheme { WorkoutContent(vm, onBack = {}, onFinished = {}) } }
        awaitCondition { vm.state.value.session?.exercises?.first()?.sets?.first()?.reps == 10 && !vm.state.value.loading }
        compose.onNodeWithTag("reps_${set.id}").performTextReplacement("oops")
        compose.onNodeWithTag("complete_${set.id}").performClick()
        compose.runOnIdle { assertNotNull(vm.state.value.error) }
        assertEquals(SetStatus.PENDING, runBlocking { sessions.getSession(id)!!.exercises.first().sets.first().status })
        compose.onNodeWithTag("reps_${set.id}").performTextReplacement("9")
        compose.onNodeWithTag("complete_${set.id}").performClick()
        awaitCondition { vm.state.value.session?.exercises?.first()?.sets?.first()?.status == SetStatus.COMPLETED }
        assertEquals(9, runBlocking { sessions.getSession(id)!!.exercises.first().sets.first().reps })
    }

    @Test fun returningAfterTheDeadlineAcknowledgesRestWithoutReplayingSoundOrVibration() {
        val id = runBlocking { sessions.startSession(program.workouts.single().id) }
        val set = runBlocking { sessions.getSession(id)!!.exercises.first().sets.first() }
        runBlocking { sessions.updateSet(set.id, 10.0, 10, null); sessions.completeSet(set.id) }
        val deadline = runBlocking { sessions.getSession(id)!!.restEndsAt!! }
        clock.current = deadline.plusMillis(100)
        var alerts = 0
        val vm = WorkoutViewModel(id, sessions, settings, object : RestTimer {
            override fun sync(session: WorkoutSession?) {}
            override suspend fun expire(sessionId: UUID, deadline: Instant) { alerts++; sessions.consumeRest(sessionId, deadline) }
        }, writer, clock).also { store.put("current", it) }
        compose.setContent { MaterialTheme { WorkoutContent(vm, {}, {}) } }
        awaitCondition { vm.state.value.session != null }
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300))
        awaitCondition { vm.state.value.session?.restExpiredAt == deadline }
        assertEquals(0, alerts)
        assertNull(runBlocking { sessions.getSession(id)!!.restEndsAt })
        assertEquals(SetStatus.COMPLETED, runBlocking { sessions.getSession(id)!!.exercises.first().sets.first().status })
        compose.onNodeWithText("Parar").performClick()
        awaitCondition { vm.state.value.session?.restExpiredAt == null }
    }

    private fun awaitCondition(condition: () -> Boolean) {
        compose.waitUntil(10_000) { Shadows.shadowOf(Looper.getMainLooper()).idle(); condition() }
    }

    @Test fun firstValuesRepeatIntoTheSecondAndThirdSetWithoutOverwritingManualValues() {
        val id = runBlocking { sessions.startSession(program.workouts.single().id) }
        val vm = model(id)
        val sets = runBlocking { sessions.getSession(id)!!.exercises.first().sets }
        compose.setContent { MaterialTheme { WorkoutContent(vm, onBack = {}, onFinished = {}) } }
        awaitCondition { compose.onAllNodesWithTag("weight_${sets[0].id}").fetchSemanticsNodes().size == 1 }
        compose.onNodeWithTag("weight_${sets[0].id}").performTextInput("10")
        compose.onNodeWithTag("reps_${sets[0].id}").performTextInput("10")
        awaitCondition { vm.state.value.pendingWrites == 0 && vm.state.value.session?.exercises?.first()?.sets?.all { it.weightKg == 10.0 && it.reps == 10 } == true }
        compose.onNodeWithTag("weight_${sets[1].id}").assertTextContains("10")
        compose.onNodeWithTag("reps_${sets[2].id}").assertTextContains("10")
        compose.onNodeWithTag("weight_${sets[1].id}").performTextReplacement("12")
        compose.onNodeWithTag("weight_${sets[0].id}").performTextReplacement("15")
        awaitCondition { vm.state.value.pendingWrites == 0 }
        val result = runBlocking { sessions.getSession(id)!!.exercises.first().sets }
        assertEquals(listOf(15.0, 12.0, 12.0), result.map { it.weightKg })
        assertTrue(result.all { it.status == SetStatus.PENDING && it.reps == 10 })
        compose.onNodeWithTag("complete_${sets[0].id}").performClick()
        awaitCondition { vm.state.value.session?.exercises?.first()?.sets?.first()?.status == SetStatus.COMPLETED }
        assertTrue(vm.state.value.session!!.exercises.first().sets.drop(1).all { it.status == SetStatus.PENDING })
        compose.onNodeWithTag("weight_${sets[1].id}").performClick()
        compose.onNodeWithText("Peso · série 2").assertExists()
        compose.onNodeWithText("Diminuir").assertExists()
        compose.onNodeWithText("Aumentar").assertExists()
        compose.runOnIdle {
            val root = compose.activity.window.decorView
            val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(image))
            val output = File("build/outputs/previews/workout-0.3.3-copying.png")
            output.parentFile!!.mkdirs()
            FileOutputStream(output).use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun fixedAdjustmentBarLabelsTheFieldStepAndActionsAndCanBeClosed() {
        val id = runBlocking { sessions.startSession(program.workouts.single().id) }
        val set = runBlocking { sessions.getSession(id)!!.exercises.first().sets.first() }
        val vm = model(id)
        compose.setContent { MaterialTheme { WorkoutContent(vm, onBack = {}, onFinished = {}) } }
        awaitCondition { compose.onAllNodesWithTag("weight_${set.id}").fetchSemanticsNodes().size == 1 }
        compose.onNodeWithTag("weight_${set.id}").performTextInput("10")
        compose.onNodeWithTag("workout_adjustment_bar").assertExists()
        compose.onNodeWithText("Peso · série 1").assertExists()
        compose.onNodeWithText("Passo: 1 kg").performClick()
        compose.onNodeWithText("2,5 kg").performClick()
        compose.onNodeWithContentDescription("Alterar peso em +2,5 kg").performClick()
        awaitCondition { vm.state.value.pendingWrites == 0 && vm.state.value.session?.exercises?.first()?.sets?.first()?.weightKg == 12.5 }
        compose.onNodeWithContentDescription("Fechar ajustes e teclado").performClick()
        awaitCondition { compose.onAllNodesWithTag("workout_adjustment_bar").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("weight_${set.id}").assertTextContains("12,5")
        compose.onNodeWithTag("weight_${set.id}").performClick().performImeAction()
        compose.onNodeWithTag("reps_${set.id}").assertIsFocused()
        compose.onNodeWithContentDescription("Fechar ajustes e teclado").performClick()
        awaitCondition { compose.onAllNodesWithTag("workout_adjustment_bar").fetchSemanticsNodes().isEmpty() }
        assertTrue(vm.state.value.session!!.exercises.first().sets.all { it.status == SetStatus.PENDING })
    }

    @Test fun keyboardNextAndDoneLogLatestValuesAndStartRestWithoutTheRowCircle() {
        val id = runBlocking { sessions.startSession(program.workouts.single().id) }
        val vm = model(id)
        val sets = runBlocking { sessions.getSession(id)!!.exercises.first().sets }
        compose.setContent { MaterialTheme { WorkoutContent(vm, onBack = {}, onFinished = {}) } }
        awaitCondition { vm.state.value.session != null }
        compose.onNodeWithTag("weight_${sets[0].id}").performTextInput("10")
        compose.onNodeWithTag("weight_${sets[0].id}").performImeAction()
        compose.onNodeWithTag("reps_${sets[0].id}").assertIsFocused()
        assertTrue(vm.state.value.session!!.exercises.first().sets.all { it.status == SetStatus.PENDING })
        compose.onNodeWithTag("reps_${sets[0].id}").performTextInput("10")
        compose.onNodeWithTag("reps_${sets[0].id}").performImeAction()
        awaitCondition { vm.state.value.pendingWrites == 0 && vm.state.value.session?.exercises?.first()?.sets?.first()?.status == SetStatus.COMPLETED }
        val saved = runBlocking { sessions.getSession(id)!! }
        assertEquals(10.0, saved.exercises.first().sets.first().weightKg!!, 0.0)
        assertEquals(10, saved.exercises.first().sets.first().reps)
        assertEquals(clock.instant(), saved.exercises.first().sets.first().completedAt)
        assertTrue(saved.exercises.first().sets.drop(1).all { it.status == SetStatus.PENDING && it.weightKg == 10.0 && it.reps == 10 })
        assertEquals(clock.instant().plusSeconds(60), saved.restEndsAt)
        compose.onNode(hasText("1:00") and hasAnyAncestor(hasTestTag("rest_bar"))).assertExists()
        compose.onNodeWithTag("workout_adjustment_bar").assertDoesNotExist()
    }

    @Test fun completionButtonLogsTheSelectedSetWhileEditingWeight() {
        val id = runBlocking { sessions.startSession(program.workouts.single().id) }
        val sets = runBlocking { sessions.getSession(id)!!.exercises.first().sets }
        runBlocking { sessions.updateSet(sets[0].id, 10.0, 10, null) }
        val vm = model(id)
        compose.setContent { MaterialTheme { WorkoutContent(vm, onBack = {}, onFinished = {}) } }
        awaitCondition { vm.state.value.session?.exercises?.first()?.sets?.get(1)?.reps == 10 }
        compose.onNodeWithTag("weight_${sets[1].id}").performTextReplacement("12")
        compose.onNodeWithTag("editor_complete_set").assertTextContains("Concluir série 2")
        compose.runOnIdle {
            val root = compose.activity.window.decorView
            val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(image))
            val output = File("build/outputs/previews/workout-0.3.3.png")
            output.parentFile!!.mkdirs()
            FileOutputStream(output).use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        compose.onNodeWithTag("editor_complete_set").performClick()
        awaitCondition { vm.state.value.pendingWrites == 0 && vm.state.value.session?.exercises?.first()?.sets?.get(1)?.status == SetStatus.COMPLETED }
        val saved = runBlocking { sessions.getSession(id)!! }
        assertEquals(listOf(SetStatus.PENDING, SetStatus.COMPLETED, SetStatus.PENDING), saved.exercises.first().sets.map { it.status })
        assertEquals(listOf(10.0, 12.0, 12.0), saved.exercises.first().sets.map { it.weightKg })
        assertEquals(clock.instant().plusSeconds(60), saved.restEndsAt)
        compose.onNodeWithTag("workout_adjustment_bar").assertDoesNotExist()
    }

    @Test fun keyboardDoneOnDurationRecordsOnlyTheTimedSet() {
        val id = runBlocking { sessions.startSession(program.workouts.single().id) }
        val vm = model(id)
        val set = runBlocking { sessions.getSession(id)!!.exercises.last().sets.single() }
        compose.setContent { MaterialTheme { WorkoutContent(vm, onBack = {}, onFinished = {}) } }
        awaitCondition { vm.state.value.session != null }
        compose.onNodeWithTag("active_workout_list").performScrollToNode(hasTestTag("duration_${set.id}"))
        compose.onNodeWithTag("duration_${set.id}").performClick()
        compose.onNodeWithTag("workout_duration_minutes").performTextInput("10")
        compose.onNodeWithTag("workout_duration_seconds").performTextInput("15")
        compose.onNodeWithTag("workout_duration_seconds").performImeAction()
        awaitCondition { vm.state.value.pendingWrites == 0 && vm.state.value.session?.exercises?.last()?.sets?.single()?.status == SetStatus.COMPLETED }
        val saved = runBlocking { sessions.getSession(id)!! }
        assertEquals(615, saved.exercises.last().sets.single().durationSeconds)
        assertTrue(saved.exercises.dropLast(1).flatMap { it.sets }.all { it.status == SetStatus.PENDING })
        assertNull(saved.restEndsAt)
        compose.onNodeWithTag("workout_adjustment_bar").assertDoesNotExist()
    }

    @Test fun fixedDurationIsOfferedAndOnlyRecordedAfterConfirmation() {
        val (id, set) = runBlocking {
            val sessionId = sessions.startSession(program.workouts.single().id)
            val treadmill = requireNotNull(sessions.getSession(sessionId)!!.exercises.last().exerciseId)
            val added = sessions.addExercise(sessionId, treadmill,
                SessionExerciseAddition(1, SetPrescription(minDurationSeconds = 600, maxDurationSeconds = 600), 0), false)
            sessionId to sessions.getSession(sessionId)!!.exercises.single { it.id == added }.sets.single()
        }
        val vm = model(id)
        compose.setContent { MaterialTheme { WorkoutContent(vm, onBack = {}, onFinished = {}) } }
        awaitCondition { vm.state.value.session != null }
        val duration = hasTestTag("duration_${set.id}")
        val prescription = hasTestTag("exercise_prescription_${set.exerciseSessionId}")
        val list = compose.onNodeWithTag("active_workout_list")
        list.performScrollToNode(prescription)
        compose.onNode(hasText("10 min") and hasAnyAncestor(prescription)).assertExists()
        list.performScrollToNode(duration)
        compose.onNode(duration).assertTextContains("10 min").assertTextContains("Meta")
        assertNull(runBlocking { sessions.getSession(id)!!.exercises.last().sets.single().durationSeconds })
        compose.onNodeWithTag("complete_${set.id}").performClick()
        awaitCondition { vm.state.value.session?.exercises?.last()?.sets?.single()?.status == SetStatus.COMPLETED }
        assertEquals(600, runBlocking { sessions.getSession(id)!!.exercises.last().sets.single().durationSeconds })
        compose.onNode(duration).assertTextContains("10 min")
        compose.onNodeWithText("Meta").assertDoesNotExist()
    }

    @Test fun missingAndInvalidValuesKeepEditingAndFocusTheFieldNeedingCorrection() {
        val id = runBlocking { sessions.startSession(program.workouts.single().id) }
        val vm = model(id)
        val set = runBlocking { sessions.getSession(id)!!.exercises.first().sets.first() }
        compose.setContent { MaterialTheme { WorkoutContent(vm, onBack = {}, onFinished = {}) } }
        awaitCondition { vm.state.value.session != null }
        compose.onNodeWithTag("weight_${set.id}").performTextInput("10")
        compose.onNodeWithTag("editor_complete_set").assertIsNotEnabled()
        compose.onNodeWithTag("complete_${set.id}").performClick()
        compose.onNodeWithTag("reps_${set.id}").assertIsFocused()
        compose.onNodeWithTag("reps_${set.id}").performTextInput("oops")
        compose.onNodeWithTag("reps_${set.id}").performImeAction()
        compose.onNodeWithTag("reps_${set.id}").assertIsFocused()
        compose.onNodeWithTag("workout_adjustment_bar").assertExists()
        assertTrue(vm.state.value.session!!.exercises.first().sets.all { it.status == SetStatus.PENDING })
        assertNull(vm.state.value.session!!.restEndsAt)
        compose.onNodeWithTag("reps_${set.id}").performTextReplacement("10")
        compose.onNodeWithTag("weight_${set.id}").performTextReplacement("oops")
        compose.onNodeWithTag("reps_${set.id}").performClick().performImeAction()
        compose.onNodeWithTag("weight_${set.id}").assertIsFocused()
        assertEquals(SetStatus.PENDING, runBlocking { sessions.getSession(id)!!.exercises.first().sets.first().status })
        compose.onNodeWithTag("weight_${set.id}").performTextReplacement("12")
        compose.onNodeWithTag("weight_${set.id}").performImeAction()
        compose.onNodeWithTag("reps_${set.id}").assertIsFocused()
        compose.onNodeWithTag("reps_${set.id}").performImeAction()
        awaitCondition { vm.state.value.pendingWrites == 0 && vm.state.value.session?.exercises?.first()?.sets?.first()?.status == SetStatus.COMPLETED }
        val saved = runBlocking { sessions.getSession(id)!!.exercises.first().sets.first() }
        assertEquals(12.0, saved.weightKg!!, 0.0)
        assertEquals(10, saved.reps)
    }

    @Test fun correctingACompletedSetClosesEditingWithoutRestartingRest() {
        val id = runBlocking { sessions.startSession(program.workouts.single().id) }
        val set = runBlocking { sessions.getSession(id)!!.exercises.first().sets.first() }
        runBlocking {
            sessions.updateSet(set.id, 10.0, 10, null)
            sessions.completeSet(set.id)
        }
        val before = runBlocking { sessions.getSession(id)!! }
        clock.current = clock.current.plusSeconds(20)
        val vm = model(id)
        compose.setContent { MaterialTheme { WorkoutContent(vm, onBack = {}, onFinished = {}) } }
        awaitCondition { vm.state.value.session?.exercises?.first()?.sets?.first()?.status == SetStatus.COMPLETED }
        compose.onNodeWithTag("weight_${set.id}").performTextReplacement("12")
        compose.onNodeWithTag("editor_complete_set").assertTextContains("Salvar correção").performClick()
        compose.onNodeWithTag("workout_adjustment_bar").assertDoesNotExist()
        compose.onNodeWithTag("reps_${set.id}").performTextReplacement("9")
        compose.onNodeWithTag("reps_${set.id}").performImeAction()
        awaitCondition { vm.state.value.pendingWrites == 0 }
        val saved = runBlocking { sessions.getSession(id)!! }
        assertEquals(12.0, saved.exercises.first().sets.first().weightKg!!, 0.0)
        assertEquals(9, saved.exercises.first().sets.first().reps)
        assertEquals(before.exercises.first().sets.first().completedAt, saved.exercises.first().sets.first().completedAt)
        assertEquals(before.restEndsAt, saved.restEndsAt)
        assertTrue(saved.exercises.first().sets.drop(1).all { it.status == SetStatus.PENDING })
        compose.onNodeWithText("0:40").assertExists()
        compose.onNodeWithTag("workout_adjustment_bar").assertDoesNotExist()
    }

    @Test fun typingDoesNotMoveFieldsWhileEachEditIsSavingOrAfterItFinishes() {
        val id = runBlocking { sessions.startSession(program.workouts.single().id) }
        val sets = runBlocking { sessions.getSession(id)!!.exercises.first().sets }
        runBlocking { sessions.updateSet(sets[0].id, 10.0, 10, null) }
        val vm = model(id)
        compose.setContent { MaterialTheme { WorkoutContent(vm, onBack = {}, onFinished = {}) } }
        awaitCondition { vm.state.value.session?.exercises?.first()?.sets?.first()?.reps == 10 }
        val field = compose.onNodeWithTag("weight_${sets[0].id}")
        field.performClick()
        compose.waitForIdle()
        val positions = sets.flatMap { listOf("weight_${it.id}", "reps_${it.id}") }
            .associateWith { compose.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }
        fun assertStablePositions() {
            positions.forEach { (tag, bounds) ->
                assertEquals("Field moved: $tag", bounds, compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot)
            }
            field.assertIsFocused()
        }
        listOf("12", "12,5", "123").forEach { text ->
            val release = CompletableDeferred<Unit>()
            writer.submit { release.await() }
            try {
                field.performTextReplacement(text)
                compose.onNodeWithText("Salvando…").assertExists()
                assertStablePositions()
            } finally { release.complete(Unit) }
            val expected = text.replace(',', '.').toDouble()
            awaitCondition { vm.state.value.pendingWrites == 0 && vm.state.value.session?.exercises?.first()?.sets?.all { it.weightKg == expected } == true }
            compose.onNodeWithText("Salvando…").assertDoesNotExist()
            assertStablePositions()
        }
        assertTrue(vm.state.value.session!!.exercises.first().sets.all { it.status == SetStatus.PENDING })
        assertNull(vm.state.value.session!!.restEndsAt)
    }

    @Test fun increasingAndDecreasingEmptyValuesDoesNotMoveFieldsOrTheAdjustmentBar() {
        val id = runBlocking { sessions.startSession(program.workouts.single().id) }
        val vm = model(id)
        val sets = runBlocking { sessions.getSession(id)!!.exercises.first().sets }
        compose.setContent { MaterialTheme { WorkoutContent(vm, onBack = {}, onFinished = {}) } }
        awaitCondition { vm.state.value.session != null }
        val field = compose.onNodeWithTag("weight_${sets[0].id}")
        field.performClick()
        compose.waitForIdle()
        val positions = (sets.map { "weight_${it.id}" } + "workout_adjustment_bar").associateWith {
            compose.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot
        }
        fun assertStablePositions() {
            positions.forEach { (tag, bounds) ->
                assertEquals("Element moved: $tag", bounds, compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot)
            }
            field.assertIsFocused()
        }
        var expected = 0.0
        listOf(1, 1, -1, -1).forEach { delta ->
            expected += delta
            val release = CompletableDeferred<Unit>()
            writer.submit { release.await() }
            try {
                compose.onNodeWithContentDescription("Alterar peso em ${if (delta > 0) "+1" else "-1"} kg").performClick()
                compose.onNodeWithText("Salvando…").assertExists()
                assertStablePositions()
            } finally { release.complete(Unit) }
            awaitCondition { vm.state.value.pendingWrites == 0 && vm.state.value.session?.exercises?.first()?.sets?.all { it.weightKg == expected } == true }
            assertStablePositions()
        }
        assertTrue(vm.state.value.session!!.exercises.first().sets.all { it.weightKg == 0.0 && it.status == SetStatus.PENDING })
    }

    private class MutableClock(@Volatile var current: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(current, zone)
        override fun instant(): Instant = current
    }
}
