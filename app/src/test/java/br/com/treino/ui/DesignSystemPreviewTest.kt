package br.com.treino.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.data.mapper.toDomain
import br.com.treino.domain.model.*
import br.com.treino.domain.repository.RestTimer
import br.com.treino.domain.usecase.*
import br.com.treino.importexport.importer.*
import br.com.treino.ui.components.*
import br.com.treino.ui.history.HistoryScreen
import br.com.treino.ui.home.*
import br.com.treino.ui.theme.*
import br.com.treino.ui.workout.*
import java.io.File
import java.io.FileOutputStream
import java.time.*
import java.util.TimeZone
import java.util.UUID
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
class DesignSystemPreviewTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: TreinoDatabase
    private lateinit var sessions: RoomSessionRepository
    private lateinit var vm: WorkoutViewModel
    private lateinit var names: Map<UUID, String>
    private lateinit var program: Program
    private lateinit var history: List<WorkoutSession>
    private lateinit var active: WorkoutSession
    private lateinit var scope: CoroutineScope
    private val store = ViewModelStore()
    private val now = Instant.parse("2026-11-11T17:30:00Z")
    private val clock = PreviewClock(now.minusSeconds(7 * 86400))
    private lateinit var originalZone: TimeZone
    @Before fun setup() = runBlocking<Unit> {
        originalZone = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"))
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), TreinoDatabase::class.java).build()
        sessions = RoomSessionRepository(db, clock)
        val programs = RoomProgramRepository(db)
        val parser = ProgramParser()
        val plan = planProgramImport(parser.parse(File("../fixtures/treino-abc.program.v1.json").readText()), emptyList())
        val materialized = plan.materialize(plan.defaultChoices, clock.instant())
        programs.importProgram(materialized.program, materialized.newExercises, emptyList())
        names = materialized.newExercises.associate { it.id to it.displayName }
        program = materialized.program
        suspend fun record(workout: WorkoutTemplate, daysAgo: Long, minutes: Long) {
            clock.at = now.minusSeconds(daysAgo * 86400)
            val id = sessions.startSession(workout.id)
            sessions.getSession(id)!!.exercises.forEach { e -> e.sets.forEach { set ->
                if (set.prescriptionSnapshot.minDurationSeconds != null) sessions.updateSet(set.id, null, null, 600)
                else sessions.updateSet(set.id, 20.0, 10, null)
                sessions.completeSet(set.id)
            } }
            clock.at = clock.at.plusSeconds(minutes * 60)
            sessions.finishSession(id)
        }
        record(program.workouts[1], 5, 47)
        record(program.workouts[0], 2, 43)
        history = db.maintenance().sessions().map { it.toDomain() }
        clock.at = now.minusSeconds(760)
        val id = sessions.startSession(program.workouts[1].id)
        val sets = sessions.getSession(id)!!.exercises.first().sets
        clock.at = now.minusSeconds(45)
        sessions.updateSet(sets[0].id, 22.0, 10, null)
        sessions.completeSet(sets[0].id)
        sessions.editSet(sets[1].id, SetValueEdit.Repetitions(9))
        sessions.editSet(sets[2].id, SetValueEdit.Repetitions(8))
        active = sessions.getSession(id)!!
        clock.at = now
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        vm = WorkoutViewModel(id, sessions, TestSettings(), object : RestTimer {
            override fun sync(session: WorkoutSession?) {}
            override suspend fun expire(sessionId: UUID, deadline: Instant) { sessions.consumeRest(sessionId, deadline) }
        }, WorkoutCommandQueue(scope), clock).also { store.put("preview", it) }
    }
    @After fun close() = runBlocking<Unit> {
        store.clear(); scope.cancel(); scope.coroutineContext.job.join(); db.close(); TimeZone.setDefault(originalZone)
    }
    private fun await(condition: () -> Boolean) { compose.waitUntil(10_000) { Shadows.shadowOf(Looper.getMainLooper()).idle(); condition() } }
    private fun capture(name: String) = compose.runOnIdle {
        val root = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val file = File("build/outputs/ficha-design/$name.png")
        file.parentFile!!.mkdirs()
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun rendersHomeWorkoutAndHistoryInBothNativeThemes() {
        var screen by mutableStateOf("home")
        var dark by mutableStateOf(false)
        compose.setContent { TreinoTheme(dark) {
            if (screen == "workout") WorkoutContent(vm, {}, {})
            else Scaffold(topBar = { TreinoPageTopBar(if (screen == "home") "Início" else "Histórico") },
                bottomBar = { TreinoNavigationBar(screen, {}) }) { padding -> Box(Modifier.padding(padding)) {
                if (screen == "home") HomeContent(HomeUiState(programs = listOf(program), selected = program, next = program.workouts[1],
                    sessions = history, loading = false, exerciseNames = names, now = now), {}, {}, {}, {}, {})
                else HistoryScreen(history, WeightUnit.KG, {})
            } }
        } }
        for (isDark in listOf(false, true)) for (page in listOf("home", "workout", "history")) {
            compose.runOnIdle { dark = isDark; screen = page }
            if (page == "workout") {
                await { vm.state.value.session != null }
                compose.onNodeWithTag("weight_${active.exercises.first().sets[1].id}").performClick()
                compose.onNodeWithTag("editor_complete_set").assertIsDisplayed()
            } else if (page == "home") {
                compose.onNodeWithTag("start_workout").assertIsDisplayed()
                val exercise = names.getValue(program.workouts[1].exercises.first().exerciseId)
                val toggle = compose.onNodeWithTag("home_exercise_toggle").performScrollTo()
                compose.onNodeWithText(exercise).assertDoesNotExist()
                toggle.performClick()
                compose.onNodeWithText(exercise).assertExists()
                toggle.performClick()
                compose.onNodeWithText(exercise).assertDoesNotExist()
            }
            else compose.onNodeWithTag("history_search").assertIsDisplayed()
            capture("${page}-${if (isDark) "dark" else "light"}")
        }
    }
    @Test fun enlargedTextAndCompactKeyboardViewportKeepCompletionUsable() {
        val set = active.exercises.first().sets[1]
        compose.setContent { TreinoTheme(true) {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.3f)) {
                Box(Modifier.width(360.dp).height(580.dp)) { WorkoutContent(vm, {}, {}) }
            }
        } }
        await { vm.state.value.session != null }
        compose.onNodeWithTag("active_workout_list").performScrollToNode(hasTestTag("weight_${set.id}"))
        compose.onNodeWithTag("weight_${set.id}").performTextReplacement("24")
        compose.onNodeWithTag("weight_${set.id}").performImeAction()
        compose.onNodeWithTag("reps_${set.id}").assertIsFocused()
        compose.onNodeWithTag("reps_${set.id}").performTextReplacement("10")
        compose.onNodeWithTag("editor_complete_set").assertIsDisplayed().performClick()
        await { vm.state.value.pendingWrites == 0 && vm.state.value.session?.exercises?.first()?.sets?.get(1)?.status == SetStatus.COMPLETED }
        val result = runBlocking { sessions.getSession(active.id)!! }
        assertEquals(24.0, result.exercises.first().sets[1].weightKg!!, 0.0)
        assertEquals(10, result.exercises.first().sets[1].reps)
    }
    @Test fun endingRestWhileEditingKeepsFieldsAndCompletionInPlace() {
        val set = active.exercises.first().sets[1]
        compose.setContent { TreinoTheme(true) { WorkoutContent(vm, {}, {}) } }
        await { vm.state.value.session != null }
        val field = compose.onNodeWithTag("weight_${set.id}")
        field.performClick()
        compose.waitForIdle()
        val tags = listOf("weight_${set.id}", "reps_${set.id}", "workout_adjustment_bar", "editor_complete_set")
        val positions = tags.associateWith { compose.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }
        clock.at = active.restEndsAt!!.plusSeconds(1)
        runBlocking { sessions.consumeRest(active.id, active.restEndsAt!!) }
        await { vm.state.value.session?.restEndsAt == null }
        assertNotNull(vm.state.value.session?.restExpiredAt)
        positions.forEach { (tag, bounds) -> assertEquals("Moved after rest ended: $tag", bounds, compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot) }
        field.assertIsFocused()
        field.performImeAction()
        compose.onNodeWithTag("reps_${set.id}").assertIsFocused()
        assertNotNull(vm.state.value.session?.restExpiredAt)
        compose.onNodeWithContentDescription("Fechar ajustes e teclado").performClick()
        compose.onNodeWithTag("rest_bar").assertIsDisplayed()
    }
    @Test fun twoHundredPercentTextKeepsTheFullValueAndCompletionVisible() {
        val set = active.exercises.first().sets[1]
        compose.setContent { TreinoTheme(true) {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                Box(Modifier.width(360.dp).height(580.dp)) { WorkoutContent(vm, {}, {}) }
            }
        } }
        await { vm.state.value.session != null }
        compose.onNodeWithTag("active_workout_list").performScrollToNode(hasTestTag("weight_${set.id}"))
        compose.onNodeWithTag("weight_${set.id}").performTextReplacement("102,5")
        compose.waitForIdle()
        val viewport = compose.onNodeWithTag("active_workout_list").fetchSemanticsNode().boundsInRoot
        val bounds = compose.onNodeWithTag("weight_${set.id}").fetchSemanticsNode().boundsInRoot
        assertTrue("Focused field must fit above the editor: $bounds in $viewport", bounds.top >= viewport.top && bounds.bottom <= viewport.bottom)
        compose.onNodeWithText("102,5 kg").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { get ->
            val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            get(results); assertTrue(results.isNotEmpty()); assertFalse("Numeric value was truncated", results.first().hasVisualOverflow)
        }
        capture("workout-dark-200")
        compose.onNodeWithTag("weight_${set.id}").performImeAction()
        compose.onNodeWithTag("reps_${set.id}").assertIsFocused().performTextReplacement("10")
        compose.onNodeWithTag("editor_complete_set").assertIsDisplayed().performClick()
        await { vm.state.value.pendingWrites == 0 && vm.state.value.session?.exercises?.first()?.sets?.get(1)?.status == SetStatus.COMPLETED }
        assertEquals(102.5, runBlocking { sessions.getSession(active.id)!! }.exercises.first().sets[1].weightKg!!, 0.0)
    }
    @Test fun allFiveNavigationLabelsFitAtTwoHundredPercentIn360Dp() {
        compose.setContent { TreinoTheme(false) {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                Box(Modifier.width(360.dp).height(300.dp)) {
                    Box(Modifier.align(androidx.compose.ui.Alignment.BottomCenter)) { TreinoNavigationBar("home", {}) }
                }
            }
        } }
        listOf("Início", "Programas", "Exercícios", "Histórico", "Ajustes").forEach { label ->
            compose.onNodeWithText(label).assertIsDisplayed().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { get ->
                val result = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                get(result); assertFalse("Navigation label clipped: $label", result.single().hasVisualOverflow)
            }
        }
        capture("navigation-light-200")
    }
    private class PreviewClock(var at: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(at, zone)
        override fun instant(): Instant = at
    }
}
