package br.com.treino.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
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
import androidx.lifecycle.Lifecycle
import android.animation.ValueAnimator
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.domain.model.*
import br.com.treino.domain.repository.RestTimer
import br.com.treino.domain.usecase.WorkoutCommandQueue
import br.com.treino.ui.components.TreinoPageTopBar
import br.com.treino.ui.exercises.ExercisesScreen
import br.com.treino.ui.guides.*
import br.com.treino.ui.programs.ProgramEditorScreen
import br.com.treino.ui.theme.TreinoTheme
import br.com.treino.ui.workout.*
import java.io.File
import java.time.*
import java.util.UUID
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "pt-rBR-w360dp-h891dp")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExerciseGuidesUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val catalog get() = GuideCatalog.load(ApplicationProvider.getApplicationContext())
    private fun await(condition: () -> Boolean) { compose.waitUntil(10_000) { Shadows.shadowOf(Looper.getMainLooper()).idle(); condition() } }
    private fun capture(name: String) = compose.runOnIdle {
        val root = ShadowDialog.getShownDialogs().lastOrNull { it.isShowing }?.window?.decorView ?: compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val file = File("build/outputs/exercise-guides-0.8.1/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
    private fun noOverflow(text: String) {
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { get ->
            val results = mutableListOf<TextLayoutResult>(); get(results)
            assertTrue(results.isNotEmpty()); results.forEach { result ->
                assertFalse(text, result.didOverflowHeight)
                for(line in 0 until result.lineCount) {
                    assertFalse(text, result.isLineEllipsized(line))
                    assertTrue(text, result.getLineRight(line)-result.getLineLeft(line) <= result.layoutInput.constraints.maxWidth+1f)
                }
            }
        }
    }

    @Test fun libraryFiltersAliasesAndCustomConsultationKeepEditingSeparate() {
        val custom = builtInExercises().first().copy(id = UUID.randomUUID(), displayName = "Meu pulley", isCustom = true)
        val repo = TestExercises(builtInExercises() + custom)
        compose.setContent { TreinoTheme(true) { androidx.compose.material3.Scaffold(topBar = { TreinoPageTopBar("Exercícios") }) { padding ->
            Box(Modifier.padding(padding)) { ExercisesScreen(repo) }
        } } }
        await { compose.onAllNodesWithText("${builtInExercises().size+1} exercícios").fetchSemanticsNodes().isNotEmpty() }
        capture("library-dark")
        compose.onNodeWithTag("guide_group_filter").performClick()
        compose.onNodeWithText("Costas").performClick()
        compose.onNodeWithTag("guide_equipment_filter").performClick()
        compose.onNodeWithText("Polia").performClick()
        compose.onNodeWithTag("exercise_search").performTextReplacement("puxada neutra")
        compose.onNodeWithText("Pulley Frente Neutra Aberta").assertIsDisplayed().performClick()
        compose.onNodeWithTag("exercise_guide_dialog").assertIsDisplayed()
        compose.onNodeWithText("Editar exercício").assertDoesNotExist()
        compose.onNodeWithContentDescription("Fechar").performClick()
        compose.onNodeWithTag("exercise_search").assertTextContains("puxada neutra")
        compose.onNodeWithTag("guide_group_filter").performClick()
        compose.onNodeWithText("Músculos: todos").performClick()
        compose.onNodeWithTag("guide_equipment_filter").performClick()
        compose.onNodeWithText("Equipamento: todos").performClick()
        compose.onNodeWithTag("exercise_search").performTextReplacement("meu pulley")
        compose.onNodeWithText("Meu pulley").performClick()
        compose.onNodeWithText("Demonstração não vinculada").assertIsDisplayed()
        compose.onNodeWithContentDescription("Editar exercício").performClick()
        compose.onNodeWithTag("exercise_name").assertTextContains("Meu pulley")
        assertEquals(builtInExercises().size+1, repo.rows.value.size)
    }

    @Test fun nativeAnimationPausesAdvancesAndRendersBothThemes() {
        var dark by mutableStateOf(true)
        val guide = catalog.entries.first()
        compose.setContent { TreinoTheme(dark) { ExerciseGuideDialog(guide.name, guide, onDismiss = {}) } }
        compose.onNodeWithText("Pausar").performScrollTo().performClick()
        compose.onNodeWithTag("guide_animation").assertContentDescriptionContains("quadro 1", substring = true)
        await { compose.onAllNodesWithTag("guide_image_${guide.variants.first().atlas.substringAfterLast('/')}_0").fetchSemanticsNodes().isNotEmpty() }
        capture("pulley-dark-frame-1")
        compose.onNodeWithText("Próximo quadro").performClick()
        compose.onNodeWithText("Quadro 2 de 2").assertIsDisplayed()
        await { compose.onAllNodesWithTag("guide_image_${guide.variants.first().atlas.substringAfterLast('/')}_1").fetchSemanticsNodes().isNotEmpty() }
        capture("pulley-dark-frame-2")
        compose.onNodeWithText("Principais: Dorsais").assertExists()
        compose.onNodeWithText("Auxiliares: Bíceps").assertExists()
        compose.onNodeWithText("Reproduzir").performClick()
        compose.mainClock.advanceTimeBy(900)
        compose.onNodeWithText("Quadro 1 de 2").assertExists()
        compose.onNodeWithText("Pausar").performClick()
        compose.runOnIdle { dark = false }
        capture("pulley-light")
    }

    @Test fun enlargedTextKeepsPlaybackButtonsEqualAndZoomAndVariantsWork() {
        val guide = catalog.entries.first { it.name == "Esteira" }
        compose.setContent { TreinoTheme(true) {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                ExerciseGuideDialog(guide.name, guide, onDismiss = {})
            }
        } }
        compose.onNodeWithText("Corrida na esteira").performScrollTo().performClick()
        compose.onNodeWithText("Pausar").performScrollTo().performClick()
        val play = compose.onNodeWithText("Reproduzir").fetchSemanticsNode().boundsInRoot
        val next = compose.onNodeWithText("Próximo quadro").fetchSemanticsNode().boundsInRoot
        assertEquals(play.height, next.height, .1f)
        capture("guide-dark-200")
        noOverflow("Reproduzir"); noOverflow("Próximo quadro")
        compose.onNodeWithText("Ampliar").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Aumentar ampliação").performScrollTo().performClick()
        compose.onNodeWithText("125%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Voltar ao guia").performClick()
        compose.onNodeWithText("Passo a passo").performScrollTo().assertIsDisplayed()
    }

    @Test fun originalIllustrationsAndStaticPlankAreAvailableOffline() {
        var selected by mutableStateOf(catalog.entries.first { it.name == "Rosca Martelo" })
        compose.setContent { TreinoTheme(false) { ExerciseGuideDialog(selected.name, selected, onDismiss = {}) } }
        compose.onNodeWithText("Pausar").performScrollTo().performClick()
        await { compose.onAllNodesWithTag("guide_image_${selected.variants.first().atlas.substringAfterLast('/')}_0").fetchSemanticsNodes().isNotEmpty() }
        capture("hammer-light-frame-1")
        compose.onNodeWithText("Próximo quadro").performClick()
        await { compose.onAllNodesWithTag("guide_image_${selected.variants.first().atlas.substringAfterLast('/')}_1").fetchSemanticsNodes().isNotEmpty() }
        capture("hammer-light-frame-2")
        compose.runOnIdle { selected = catalog.entries.first { it.name == "Prancha" } }
        compose.onNodeWithText("Posição estática · mantenha a postura").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Próximo quadro").assertDoesNotExist()
        compose.onNodeWithText("Ampliar").assertExists()
        compose.onNodeWithText("Créditos das demonstrações").performScrollTo().performClick()
        compose.onNodeWithText("Arte anatômica original criada com IA", substring=true).assertExists()
    }

    @Test fun atlasViewportsRenderDistinctFrames() {
        val variants = listOf("Pulley Frente Neutra Aberta", "Rosca Martelo", "Leg Press Horizontal", "Banco Extensor", "Pulldown Máquina")
            .map { name -> catalog.entries.first { it.name == name }.variants.first() }
        var selected by mutableStateOf(variants.first())
        var frame by mutableIntStateOf(0)
        compose.setContent { TreinoTheme(false) {
            Column(Modifier.padding(16.dp)) {
                androidx.compose.material3.Text(selected.title)
                ExerciseGuideFrame(selected, frame, Modifier.fillMaxWidth().aspectRatio(1f))
            }
        } }
        for(variant in variants) {
            val images = mutableListOf<Bitmap>()
            for(index in 0..1) {
                compose.runOnIdle { selected=variant;frame=index }
                await { compose.onAllNodesWithTag("guide_image_${variant.atlas.substringAfterLast('/')}_$index").fetchSemanticsNodes().isNotEmpty() }
                capture("art-${variant.title.take(12).replace(' ','-')}-$index")
                compose.runOnIdle {
                    val root=compose.activity.window.decorView
                    images += Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
                }
            }
            assertFalse(variant.title, images[0].sameAs(images[1]))
            images.forEach { it.recycle() }
        }
    }

    @Test fun reducedMotionKeepsManualFramesAndBackgroundStopsPlayback() {
        val scale = ValueAnimator::class.java.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType)
        scale.invoke(null, 0f)
        try {
            val guide = catalog.entries.first()
            compose.setContent { TreinoTheme { ExerciseGuideDialog(guide.name, guide, onDismiss = {}) } }
            compose.onNodeWithText("Reproduzir").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithText("Próximo quadro").performClick()
            compose.onNodeWithText("Quadro 2 de 2").assertIsDisplayed()
            compose.mainClock.advanceTimeBy(2000)
            compose.onNodeWithText("Quadro 2 de 2").assertExists()
            scale.invoke(null, 1f)
            compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            compose.onNodeWithText("Reproduzir").assertIsEnabled().performClick()
            compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
            compose.mainClock.advanceTimeBy(2000)
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            compose.onNodeWithText("Pausar").performClick()
            compose.onNodeWithText("Quadro 2 de 2").assertExists()
        } finally { scale.invoke(null, 1f) }
    }

    @Test fun selectionPreviewDoesNotAddExerciseUntilItsRowIsChosen() {
        val repo = TestPrograms()
        compose.setContent { TreinoTheme { ProgramEditorScreen(repo, TestExercises(builtInExercises()), null) {} } }
        compose.onNodeWithTag("program_name").performTextReplacement("Meu programa")
        compose.onNodeWithTag("add_workout").performScrollTo().performClick()
        compose.onNodeWithTag("add_exercise").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Como executar Pulley Frente Neutra Aberta").performClick()
        compose.onNodeWithTag("exercise_guide_dialog").assertIsDisplayed()
        compose.onNodeWithContentDescription("Fechar").performClick()
        compose.onNodeWithText("Escolher exercício").assertExists()
        assertTrue(repo.rows.value.isEmpty())
        compose.onNodeWithText("Pulley Frente Neutra Aberta").performClick()
        compose.onNodeWithTag("save_program").performClick()
        await { repo.rows.value.size == 1 }
        assertEquals(1, repo.rows.value.single().workouts.single().exercises.size)
    }

    @Test fun guideDuringWorkoutPreservesDraftRestSessionAndHistoryAccess() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), TreinoDatabase::class.java).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = ViewModelStore()
        try {
            val seeds = builtInExercises()
            val exercises = RoomExerciseRepository(db).apply { ensureBuiltIns(seeds) }
            val programs = RoomProgramRepository(db)
            val at = Instant.parse("2026-11-13T14:00:00Z")
            val pid = UUID.randomUUID(); val wid = UUID.randomUUID(); val eid = UUID.randomUUID()
            val template = WorkoutExerciseTemplate(eid, wid, seeds.first().id, 0, restSeconds = 60,
                sets = List(3) { SetTemplate(UUID.randomUUID(), eid, it, prescription = SetPrescription(targetReps = 10)) })
            programs.saveProgram(Program(pid, "ABC", "", at, at, listOf(WorkoutTemplate(wid, pid, "Treino A", 0, listOf(template)))))
            val sessions = RoomSessionRepository(db, Clock.fixed(at, ZoneOffset.UTC))
            val active = sessions.getSession(sessions.startSession(wid))!!
            sessions.updateSet(active.exercises.first().sets.first().id, 10.0, 10, null)
            sessions.completeSet(active.exercises.first().sets.first().id)
            val timer = object : RestTimer {
                override fun sync(session: WorkoutSession?) {}
                override suspend fun expire(sessionId: UUID, deadline: Instant) {}
            }
            val vm = WorkoutViewModel(active.id, sessions, TestSettings(), timer, WorkoutCommandQueue(scope), Clock.fixed(at, ZoneOffset.UTC))
            store.put("workout", vm)
            var historyId: UUID? = null
            compose.setContent { TreinoTheme(true) { WorkoutContent(vm, {}, {}, { historyId = it }, seeds) } }
            await { vm.state.value.session != null }
            val set = active.exercises.first().sets[1]
            compose.onNodeWithTag("weight_${set.id}").performTextReplacement("12,5")
            compose.onNodeWithTag("reps_${set.id}").performTextReplacement("9")
            await { vm.state.value.pendingWrites == 0 }
            val before = sessions.getSession(active.id)!!
            val drafts = vm.state.value.drafts
            compose.onNodeWithContentDescription("Como executar Pulley Frente Neutra Aberta").performClick()
            compose.onNodeWithTag("exercise_guide_dialog").assertIsDisplayed()
            compose.onNodeWithContentDescription("Fechar").performClick()
            compose.onNodeWithTag("weight_${set.id}").assertTextContains("12,5")
            compose.onNodeWithTag("reps_${set.id}").assertTextContains("9")
            assertEquals(drafts, vm.state.value.drafts)
            assertEquals(before, sessions.getSession(active.id))
            compose.onNodeWithContentDescription("Ver histórico de Pulley Frente Neutra Aberta").performClick()
            assertEquals(seeds.first().id, historyId)
            assertEquals(60, sessions.getSession(active.id)!!.restEndsAt!!.epochSecond - at.epochSecond)
        } finally {
            compose.runOnIdle { store.clear() }; scope.cancel(); scope.coroutineContext.job.join(); db.close()
        }
    }
}
