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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.domain.model.*
import br.com.treino.domain.repository.RestTimer
import br.com.treino.domain.usecase.WorkoutCommandQueue
import br.com.treino.importexport.importer.*
import br.com.treino.ui.components.TreinoPageTopBar
import br.com.treino.ui.programs.*
import br.com.treino.ui.settings.SettingsScreen
import br.com.treino.ui.theme.TreinoTheme
import br.com.treino.ui.workout.*
import java.io.File
import java.io.FileOutputStream
import java.time.*
import java.util.UUID
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "pt-rBR-w360dp-h891dp")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LayoutConsistencyUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: TreinoDatabase
    private lateinit var programs: RoomProgramRepository
    private lateinit var exercises: RoomExerciseRepository
    private lateinit var vm: WorkoutViewModel
    private lateinit var program: Program
    private lateinit var names: Map<UUID, String>
    private lateinit var scope: CoroutineScope
    private val store = ViewModelStore()
    @Before fun setup() = runBlocking<Unit> {
        val clock = Clock.fixed(Instant.parse("2026-11-11T17:30:00Z"), ZoneOffset.UTC)
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), TreinoDatabase::class.java).build()
        programs = RoomProgramRepository(db); exercises = RoomExerciseRepository(db)
        val sessions = RoomSessionRepository(db, clock)
        val plan = planProgramImport(ProgramParser().parse(File("../fixtures/treino-abc.program.v1.json").readText()), emptyList())
        val materialized = plan.materialize(plan.defaultChoices, clock.instant())
        programs.importProgram(materialized.program, materialized.newExercises, emptyList())
        program = materialized.program; names = materialized.newExercises.associate { it.id to it.displayName }
        val id = sessions.startSession(program.workouts.first().id)
        val set = sessions.getSession(id)!!.exercises.first().sets.first()
        sessions.updateSet(set.id, 10.0, 8, null); sessions.completeSet(set.id)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        vm = WorkoutViewModel(id, sessions, TestSettings(), object : RestTimer {
            override fun sync(session: WorkoutSession?) {}
            override suspend fun expire(sessionId: UUID, deadline: Instant) {}
        }, WorkoutCommandQueue(scope), clock).also { store.put("layout", it) }
    }
    @After fun close() {
        compose.runOnIdle { store.clear(); compose.activity.viewModelStore.clear() }
        runBlocking { scope.cancel(); scope.coroutineContext.job.join(); db.close() }
    }
    private fun await(condition: () -> Boolean) { compose.waitUntil(10_000) { Shadows.shadowOf(Looper.getMainLooper()).idle(); condition() } }
    private fun capture(name: String) = compose.runOnIdle {
        val root = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        root.draw(canvas)
        // Bottom sheets are separate native windows; render their visible layers as well as the activity.
        val origin = IntArray(2); root.getLocationOnScreen(origin)
        org.robolectric.shadows.ShadowDialog.getShownDialogs().filter { it.isShowing }.forEach { dialog ->
            dialog.window?.decorView?.takeIf { it !== root && it.width > 0 && it.height > 0 }?.let { layer ->
                val position = IntArray(2); layer.getLocationOnScreen(position)
                canvas.save(); canvas.translate((position[0] - origin[0]).toFloat(), (position[1] - origin[1]).toFloat())
                layer.draw(canvas); canvas.restore()
            }
        }
        val file = File("build/outputs/layout-0.7.1/$name.png"); file.parentFile!!.mkdirs()
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun assertNoTextOverflow(node: SemanticsNodeInteraction, oneLine: Boolean = false) {
        val results = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { get -> get(results) }
        assertTrue(results.isNotEmpty())
        if (results.any { it.didOverflowHeight || (0 until it.lineCount).any { line -> it.getLineRight(line) - it.getLineLeft(line) > it.layoutInput.constraints.maxWidth + 1f } }) capture("failure-${results.first().layoutInput.text.toString().take(20).replace(" ", "-")}")
        results.forEach {
            // A paragraph can keep the full available width while Text wraps its bounds to the glyphs.
            assertFalse("Label clipped vertically: ${it.layoutInput.text}", it.didOverflowHeight)
            for (line in 0 until it.lineCount) {
                assertFalse("Label ellipsized", it.isLineEllipsized(line))
                assertTrue("Label exceeds its available width: ${it.layoutInput.text}",
                    it.getLineRight(line) - it.getLineLeft(line) <= it.layoutInput.constraints.maxWidth + 1f)
            }
            if (oneLine) assertEquals(1, it.lineCount)
        }
    }
    private fun assertSameBounds(first: SemanticsNodeInteraction, second: SemanticsNodeInteraction) {
        val a = first.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val b = second.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals("Different top edge", a.top, b.top, .1f)
        assertEquals("Different bottom edge", a.bottom, b.bottom, .1f)
    }
    private fun assertPair(tag: String, primary: String, secondary: String) {
        val a = compose.onNode(hasText(primary) and hasAnyAncestor(hasTestTag(tag)))
        val b = compose.onNode(hasText(secondary) and hasAnyAncestor(hasTestTag(tag)))
        assertSameBounds(a, b); assertNoTextOverflow(a); assertNoTextOverflow(b)
    }
    @Test fun settingsAndProgramsKeepButtonsAlignedAndContentSeparatedAtNormalAndLargeText() {
        var screen by mutableStateOf("settings")
        var scale by mutableFloatStateOf(1f)
        var settings by mutableStateOf(AppSettings())
        compose.setContent { TreinoTheme(true) {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
                Scaffold(topBar = { TreinoPageTopBar(if (screen == "settings") "Ajustes" else "Programas") }) { padding -> Box(Modifier.padding(padding)) {
                    if (screen == "settings") SettingsScreen(settings, false, {}, {}, { settings = settings.copy(weightUnit = it) }, { settings = settings.copy(theme = it) })
                    else ProgramsScreen(listOf(program), {}, {}, {}, {}, program.id)
                } }
            }
        } }
        for (fontScale in listOf(1f, 1.3f, 2f)) {
            compose.runOnIdle { scale = fontScale; screen = "settings" }
            for (selected in AppTheme.entries) {
                compose.runOnIdle { settings = settings.copy(theme = selected) }
                compose.onNodeWithTag("theme_options").performScrollTo()
                val first = compose.onNodeWithTag("theme_option_SYSTEM")
                assertSameBounds(first, compose.onNodeWithTag("theme_option_LIGHT"))
                assertSameBounds(first, compose.onNodeWithTag("theme_option_DARK"))
                assertNoTextOverflow(compose.onNodeWithText("Sistema"), oneLine = fontScale == 1f)
            }
            if (fontScale == 1f) {
                compose.runOnIdle { settings = settings.copy(theme = AppTheme.SYSTEM) }
                compose.onNodeWithTag("unit_options").performScrollTo()
                assertSameBounds(compose.onNodeWithTag("unit_option_KG"), compose.onNodeWithTag("unit_option_LB"))
                capture("settings-dark")
            }
            compose.runOnIdle { screen = "programs" }
            val create = compose.onNodeWithTag("create_program").fetchSemanticsNode().boundsInRoot
            val import = compose.onNodeWithTag("import_program")
            assertTrue("Stacked actions need a visible gap", import.fetchSemanticsNode().boundsInRoot.top - create.bottom >= 11.9f)
            assertSameBounds(import, compose.onNodeWithTag("example_program"))
            if (fontScale == 1f) {
                val first = compose.onNodeWithTag("program_workout_${program.workouts[0].id}").fetchSemanticsNode().boundsInRoot
                val second = compose.onNodeWithTag("program_workout_${program.workouts[1].id}").fetchSemanticsNode().boundsInRoot
                assertTrue("Workout labels need breathing room", second.top - first.bottom >= 7.9f)
                capture("programs-dark")
            }
        }
    }
    @Test fun actualEditorPrescriptionAndFinishPairsMatchAtNormalAndLargeText() {
        var screen by mutableStateOf("editor")
        var scale by mutableFloatStateOf(1f)
        compose.setContent { TreinoTheme(true) {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
                if (screen == "editor") ProgramEditorScreen(programs, exercises, program.id, {})
                else WorkoutContent(vm, {}, {})
            }
        } }
        for (fontScale in listOf(1f, 1.3f, 2f)) {
            compose.runOnIdle { scale = fontScale; screen = "editor" }
            await { compose.onAllNodesWithTag("save_program").fetchSemanticsNodes().isNotEmpty() }
            assertPair("program_actions", "Salvar", "Cancelar")
            compose.onNodeWithText(program.workouts.first().name).performScrollTo().performClick()
            assertPair("program_actions", "Salvar", "Cancelar")
            if (fontScale == 1f) capture("program-editor-dark")
            val exerciseName = names.getValue(program.workouts.first().exercises.first().exerciseId)
            compose.onNodeWithText(exerciseName).performScrollTo().performClick()
            assertPair("prescription_actions", "Aplicar ao treino", "Cancelar")
            if (fontScale == 1f) capture("prescription-dark")
            compose.onNode(hasText("Cancelar") and hasAnyAncestor(hasTestTag("prescription_actions"))).performClick()
            compose.runOnIdle { screen = "finish"; vm.showFinish() }
            await { compose.onAllNodesWithTag("finish_actions").fetchSemanticsNodes().isNotEmpty() }
            assertPair("finish_actions", "Salvar treino", "Voltar ao treino")
            if (fontScale == 1f) capture("finish-dark")
            compose.runOnIdle { vm.hideFinish() }
        }
    }
}
