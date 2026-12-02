package br.com.treino.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import br.com.treino.ui.theme.TreinoTheme as MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.navigation.compose.*
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.domain.model.*
import br.com.treino.domain.repository.RestTimer
import br.com.treino.domain.usecase.WorkoutCommandQueue
import br.com.treino.ui.history.*
import br.com.treino.ui.home.HomeScreen
import br.com.treino.ui.workout.*
import java.io.File
import java.io.FileOutputStream
import java.time.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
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
class HistoryUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: TreinoDatabase
    private lateinit var programs: RoomProgramRepository
    private lateinit var sessions: RoomSessionRepository
    private lateinit var catalog: RoomExerciseRepository
    private lateinit var program: Program
    private lateinit var lift: Exercise
    private val settings = TestSettings()
    private val at = Instant.parse("2026-11-11T12:00:00Z")
    private val clock = TestClock(at)
    private val store = ViewModelStore()
    private lateinit var scope: CoroutineScope
    private lateinit var writer: WorkoutCommandQueue

    @Before fun setup() = runBlocking<Unit> {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), TreinoDatabase::class.java).build()
        programs = RoomProgramRepository(db)
        sessions = RoomSessionRepository(db, clock)
        catalog = RoomExerciseRepository(db)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        writer = WorkoutCommandQueue(scope)
        lift = Exercise(UUID.randomUUID(), "Supino antigo", "supino antigo", "Halteres", "", true, at, at)
        val treadmill = lift.copy(id = UUID.randomUUID(), displayName = "Esteira", normalizedName = "esteira", equipment = "Esteira")
        catalog.saveExercise(lift)
        catalog.saveExercise(treadmill)
        val programId = UUID.randomUUID()
        val workoutId = UUID.randomUUID()
        val exercises = listOf(lift, treadmill).mapIndexed { index, e ->
            val templateId = UUID.randomUUID()
            val prescription = if (index == 0) SetPrescription(targetReps = 10) else SetPrescription(minDurationSeconds = 480, maxDurationSeconds = 720)
            WorkoutExerciseTemplate(templateId, workoutId, e.id, index, notes = if (index == 0) "Ajustar o banco" else "", restSeconds = 60,
                sets = List(if (index == 0) 3 else 1) {
                    SetTemplate(UUID.randomUUID(), templateId, it, if (index == 0 && it == 0) SetType.WARMUP else SetType.WORKING, prescription)
                })
        }
        program = Program(programId, "Programa", "", at, at, listOf(WorkoutTemplate(workoutId, programId, "Treino antigo", 0, exercises)))
        programs.saveProgram(program)
    }

    @After fun close() = runBlocking<Unit> {
        store.clear()
        scope.coroutineContext.job.cancelAndJoin()
        db.close()
    }

    private fun record(): WorkoutSession = runBlocking {
        val id = sessions.startSession(program.workouts.single().id)
        val s = sessions.getSession(id)!!
        sessions.updateSet(s.exercises[0].sets[0].id, 10.0, 10, null)
        sessions.completeSet(s.exercises[0].sets[0].id)
        sessions.updateSet(s.exercises[0].sets[1].id, 12.0, 8, null)
        sessions.completeSet(s.exercises[0].sets[1].id)
        sessions.updateSet(s.exercises[1].sets.single().id, null, null, 600)
        sessions.completeSet(s.exercises[1].sets.single().id)
        clock.current = clock.current.plusSeconds(1800)
        sessions.finishSession(id, "Treino da manhã")
        sessions.getSession(id)!!
    }

    private fun history(start: String = "history") {
        compose.setContent { MaterialTheme {
            val saved by sessions.observeSessions().collectAsState(initial = emptyList())
            val preferences by settings.settings.collectAsState(initial = AppSettings())
            val nav = rememberNavController()
            NavHost(nav, startDestination = start) {
                historyDestinations(nav, { saved }, { preferences.weightUnit })
            }
        } }
    }

    @Test fun opensSavedSnapshotSeriesNotesAndDurationAfterDeletingItsTemplate() {
        val original = record()
        runBlocking {
            catalog.saveExercise(lift.copy(displayName = "Supino novo", normalizedName = "supino novo", equipment = "Barra"))
            programs.deleteProgram(program.id)
        }
        val saved = runBlocking { sessions.getSession(original.id)!! }
        history()
        await { compose.onAllNodesWithTag("history_${saved.id}").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("history_${saved.id}").performClick()
        compose.onNodeWithText("Treino antigo").assertExists()
        compose.onNodeWithText("Duração: 30:00").assertExists()
        compose.onNodeWithText("Volume: 96 kg").assertExists()
        compose.onNodeWithText("2 exercícios • 2 séries concluídas").assertExists()
        compose.onNodeWithText("Notas: Treino da manhã").assertExists()
        compose.onNodeWithText("Equipamento: Halteres").assertExists()
        compose.onNodeWithText("Notas: Ajustar o banco").assertExists()
        compose.onNodeWithText("10 kg × 10 rep.").assertExists()
        capture("history-0.3.2.png")
        val list = compose.onNodeWithTag("workout_history_detail")
        list.performScrollToNode(hasText("Aquecimento"))
        compose.onNodeWithText("Aquecimento").assertExists()
        list.performScrollToNode(hasText("Valor preenchido, não confirmado: 12 kg × 8 rep."))
        compose.onNodeWithText("Pulada").assertExists()
        list.performScrollToNode(hasText("Tempo: 10:00"))
        compose.onNodeWithText("Tempo: 10:00").assertExists()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        assertEquals(saved, runBlocking { sessions.getSession(saved.id) })
        assertTrue(runBlocking { programs.observePrograms().first() }.isEmpty())
    }

    @Test fun searchesAndReturnsToTheQueryAfterOpeningAnOlderWorkout() {
        val older = record()
        program = program.copy(workouts = program.workouts.map { it.copy(name = "Treino novo") })
        runBlocking { programs.saveProgram(program) }
        clock.current = at.plusSeconds(86400)
        val newer = record()
        val active = runBlocking { sessions.startSession(program.workouts.single().id) }
        history()
        await { compose.onAllNodesWithTag("history_${newer.id}").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("history_${active}").assertDoesNotExist()
        compose.onNodeWithTag("history_search").performTextInput("TREINO ANTIGO")
        compose.onNodeWithTag("history_${newer.id}").assertDoesNotExist()
        compose.onNodeWithTag("history_${older.id}").performClick()
        compose.onNodeWithContentDescription("Voltar").performClick()
        compose.onNodeWithTag("history_search").assertTextContains("TREINO ANTIGO")
        compose.onNodeWithTag("history_search").performTextReplacement("Inexistente")
        compose.onNodeWithText("Nenhum treino encontrado para esta busca.").assertExists()
        compose.onNodeWithTag("history_search").performTextReplacement("esteira")
        compose.onNodeWithTag("history_${newer.id}").assertExists()
        compose.onNodeWithTag("history_${older.id}").assertExists()
        runBlocking { settings.setWeightUnit(WeightUnit.LB) }
        await { compose.onAllNodes(hasText("211,64 lb", substring = true)).fetchSemanticsNodes().size == 2 }
    }

    @Test fun opensExerciseHistoryAcrossRenamesAndThenTheFullWorkout() {
        val older = record()
        runBlocking { catalog.saveExercise(lift.copy(displayName = "Supino novo", normalizedName = "supino novo")) }
        clock.current = at.plusSeconds(86400)
        val newer = record()
        val active = runBlocking { sessions.startSession(program.workouts.single().id) }
        history("history/${newer.id}")
        await { compose.onAllNodesWithTag("workout_history_detail").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Ver histórico de Supino novo").performClick()
        compose.onNodeWithTag("exercise_history_list").assertExists()
        compose.onNodeWithText("Supino novo").assertExists()
        compose.onNodeWithTag("exercise_history_list").performScrollToNode(hasText("Supino antigo"))
        compose.onNodeWithText("Supino antigo").assertExists()
        compose.onNodeWithTag("exercise_history_list").performScrollToNode(hasTestTag("open_history_${older.exercises[0].id}"))
        compose.onNodeWithTag("open_history_${older.exercises[0].id}").performClick()
        compose.onNodeWithTag("workout_history_detail").assertExists()
        compose.onNodeWithText("Equipamento: Halteres").assertExists()
        assertNull(runBlocking { sessions.getSession(active)!!.finishedAt })
        compose.onNodeWithContentDescription("Voltar").performClick()
        compose.onNodeWithTag("exercise_history_list").assertExists()
    }

    @Test fun consultingHistoryFromAnActiveExerciseAndHomePreservesTheWorkout() {
        val saved = record()
        clock.current = at.plusSeconds(86400)
        val activeId = runBlocking { sessions.startSession(program.workouts.single().id) }
        val active = runBlocking { sessions.getSession(activeId)!! }
        runBlocking {
            sessions.editSet(active.exercises.first().sets.first().id, SetValueEdit.Weight(15.0))
            sessions.completeSet(active.exercises.first().sets.first().id)
        }
        val before = runBlocking { sessions.getSession(activeId)!! }
        val vm = WorkoutViewModel(activeId, sessions, settings, object : RestTimer {
            override fun sync(session: WorkoutSession?) {}
            override suspend fun expire(sessionId: UUID, deadline: Instant) {}
        }, writer, clock).also { store.put("active", it) }
        compose.setContent { MaterialTheme {
            val savedSessions by sessions.observeSessions().collectAsState(initial = emptyList())
            val nav = rememberNavController()
            NavHost(nav, startDestination = "home") {
                composable("home") { HomeScreen(programs, sessions, onSession = { nav.navigate("active") }, onPrograms = {}, onEdit = {},
                    onHistory = { nav.navigate("history/$it") }) }
                composable("active") { WorkoutContent(vm, onBack = { nav.popBackStack() }, onFinished = {},
                    onExerciseHistory = { nav.navigate("exercise-history/$it") }) }
                historyDestinations(nav, { savedSessions }, { WeightUnit.KG })
            }
        } }
        await { compose.onAllNodesWithTag("resume_workout").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("resume_workout").performClick()
        await { vm.state.value.session != null }
        compose.onNodeWithContentDescription("Ver histórico de Supino antigo").performClick()
        compose.onNodeWithTag("exercise_history_list").assertExists()
        compose.onNodeWithText("10 kg × 10 rep.").assertExists()
        compose.onNodeWithContentDescription("Voltar").performClick()
        compose.onNodeWithTag("weight_${before.exercises.first().sets.first().id}").assertTextContains("15")
        compose.onNode(hasText("1:00") and hasAnyAncestor(hasTestTag("rest_bar"))).assertExists()
        assertEquals(before, runBlocking { sessions.getSession(activeId) })
        compose.onNodeWithContentDescription("Voltar").performClick()
        compose.onNodeWithTag("recent_${saved.id}").performScrollTo().performClick()
        compose.onNodeWithTag("workout_history_detail").assertExists()
        assertEquals(before, runBlocking { sessions.getSession(activeId) })
    }

    private fun await(condition: () -> Boolean) {
        compose.waitUntil(10_000) { Shadows.shadowOf(Looper.getMainLooper()).idle(); condition() }
    }
    private fun capture(name: String) = compose.runOnIdle {
        val root = compose.activity.window.decorView
        val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(image))
        val file = File("build/outputs/previews/$name")
        file.parentFile!!.mkdirs()
        FileOutputStream(file).use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private class TestClock(var current: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(current, zone)
        override fun instant(): Instant = current
    }
}
