package br.com.treino.ui

import android.app.Application
import android.os.Looper
import br.com.treino.ui.theme.TreinoTheme as MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.domain.model.*
import br.com.treino.domain.repository.RestTimer
import br.com.treino.domain.usecase.WorkoutCommandQueue
import br.com.treino.importexport.BackupFixture
import br.com.treino.ui.workout.*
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
class SessionActionsUiTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var db: TreinoDatabase
    private lateinit var sessions: RoomSessionRepository
    private lateinit var vm: WorkoutViewModel
    private lateinit var active: WorkoutSession
    private lateinit var scope: CoroutineScope
    private val store = ViewModelStore()
    private val clock = Clock.fixed(BackupFixture.at, ZoneOffset.UTC)
    @Before fun setup() {
        val choices = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), TreinoDatabase::class.java).build()
        val settings = TestSettings()
        val data = RoomDataMaintenance(db, settings, clock)
        data.restore(data.preview(BackupFixture.document()))
        settings.setWeightUnit(WeightUnit.KG)
        sessions = RoomSessionRepository(db, clock)
        active = sessions.getSession(sessions.startSession(BackupFixture.id(2)))!!
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        vm = WorkoutViewModel(active.id, sessions, settings, object : RestTimer {
            override fun sync(session: WorkoutSession?) {}
            override suspend fun expire(sessionId: UUID, deadline: Instant) {}
        }, WorkoutCommandQueue(scope), clock).also { store.put("workout", it) }
            RoomExerciseRepository(db).observeExercises().first()
        }
        compose.setContent { MaterialTheme { WorkoutContent(vm, {}, {}, exerciseChoices = choices) } }
        await { vm.state.value.session != null }
    }
    @After fun close() = runBlocking<Unit> { store.clear(); scope.cancel(); scope.coroutineContext.job.join(); db.close() }
    private fun await(condition: () -> Boolean) { compose.waitUntil(10_000) { Shadows.shadowOf(Looper.getMainLooper()).idle(); condition() } }
    @Test fun workoutAndExerciseNotesAreSavedWithTheFinishedSession() {
        compose.onNodeWithContentDescription("Opções do treino").performClick()
        compose.onNodeWithText("Notas deste treino").performClick()
        compose.onNodeWithTag("session_notes").performTextReplacement("Notas da sessão")
        compose.onNodeWithText("Salvar").performClick()
        await { vm.state.value.session?.notes == "Notas da sessão" }
        compose.onNodeWithContentDescription("Ações de Supino").performClick()
        compose.onNodeWithText("Observações").performClick()
        compose.onNodeWithTag("session_notes").performTextReplacement("Banco 3")
        compose.onNodeWithText("Salvar").performClick()
        await { vm.state.value.session?.exercises?.first()?.notes == "Banco 3" }
        compose.onNodeWithText("Finalizar").performClick()
        compose.onNodeWithText("Salvar treino").performClick()
        await { vm.state.value.session?.finishedAt != null }
        val result = runBlocking { sessions.getSession(active.id)!! }
        assertEquals("Notas da sessão", result.notes)
        assertEquals("Banco 3", result.exercises.first().notes)
        assertEquals("Template note", runBlocking { RoomProgramRepository(db).getProgram(BackupFixture.id(1))!!.workouts.single().exercises.first().notes })
    }
    @Test fun workoutOptionsReorderTheActiveSessionAndFollowTheMovedExercise() {
        val original=vm.state.value.session!!
        val template=runBlocking {RoomProgramRepository(db).getProgram(BackupFixture.id(1))}
        val first=original.exercises.first().id
        compose.onNodeWithContentDescription("Opções do treino").performClick()
        compose.onNodeWithText("Organizar exercícios").performClick()
        compose.onNodeWithTag("order_down_$first").performClick()
        compose.onNodeWithTag("save_workout_order").performClick()
        await {vm.state.value.pendingWrites==0 && vm.state.value.session?.exercises?.last()?.id==first}
        compose.onNodeWithTag("workout_order_sheet").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(64)
        compose.waitForIdle()
        compose.onNodeWithTag("exercise_title_$first",useUnmergedTree=true).assertIsDisplayed()
        val changed=vm.state.value.session!!
        assertEquals(original.exercises.associate {it.id to it.sets},changed.exercises.associate {it.id to it.sets})
        assertEquals(original.restEndsAt,changed.restEndsAt)
        assertEquals(template,runBlocking {RoomProgramRepository(db).getProgram(BackupFixture.id(1))})
    }
    @Test fun replacementTodayPreservesCompletedOriginalAndDropsOnlyReplacedPendingDrafts() {
        val set = active.exercises.first().sets.first()
        compose.onNodeWithTag("weight_${set.id}").performTextInput("10")
        compose.onNodeWithTag("reps_${set.id}").performTextInput("10")
        compose.onNodeWithTag("editor_complete_set").performClick()
        await { vm.state.value.session?.exercises?.first()?.sets?.first()?.status == SetStatus.COMPLETED }
        compose.onNodeWithTag("weight_${active.exercises.first().sets[1].id}").performTextInput("oops")
        compose.onNodeWithContentDescription("Ações de Supino").performClick()
        compose.onNodeWithText("Trocar exercício").performClick()
        compose.onNode(hasText("Esteira") and hasAnyAncestor(hasTestTag("replacement_choices"))).performClick()
        compose.onNodeWithTag("apply_replacement").performClick()
        await { vm.state.value.pendingWrites == 0 && vm.state.value.session?.exercises?.getOrNull(1)?.isTemporary == true }
        val result = vm.state.value.session!!
        assertTrue(result.exercises[1].sets.all { it.weightKg == null && it.reps == null && it.status == SetStatus.PENDING })
        assertTrue("Stale invalid fields: ${vm.state.value.invalid}, drafts: ${vm.state.value.drafts}", vm.state.value.invalid.isEmpty())
        assertNotNull(result.restEndsAt)
        assertEquals(SetStatus.COMPLETED, result.exercises.first().sets.single().status)
        await { vm.state.value.previous[vm.state.value.session?.exercises?.getOrNull(1)?.id]?.exerciseId == BackupFixture.id(5) }
        assertEquals(BackupFixture.id(3), runBlocking { RoomProgramRepository(db).getProgram(BackupFixture.id(1))!!.workouts.single().exercises.first().exerciseId })
    }
    @Test fun futureReplacementChangesPendingSessionAndProgramTogether() {
        compose.onNodeWithContentDescription("Ações de Supino").performClick()
        compose.onNodeWithText("Trocar exercício").performClick()
        compose.onNode(hasText("Esteira") and hasAnyAncestor(hasTestTag("replacement_choices"))).performClick()
        compose.onNodeWithText("Neste treino e no programa").performScrollTo().performClick()
        compose.onNodeWithTag("apply_replacement").performClick()
        await { vm.state.value.pendingWrites == 0 && runBlocking { RoomProgramRepository(db).getProgram(BackupFixture.id(1))!!.workouts.single().exercises.first().exerciseId == BackupFixture.id(5) } }
        assertEquals(BackupFixture.id(5), runBlocking { sessions.getSession(active.id) }!!.exercises.first().exerciseId)
        compose.onAllNodesWithContentDescription("Ações de Esteira").onFirst().assertExists()
    }
    @Test fun unmarkAndUndoThroughTheUiPreserveTheRestDeadline() {
        val set = active.exercises.first().sets.first()
        compose.onNodeWithTag("weight_${set.id}").performTextReplacement("10")
        compose.onNodeWithTag("reps_${set.id}").performTextReplacement("10")
        compose.onNodeWithTag("editor_complete_set").performClick()
        await { vm.state.value.pendingWrites == 0 && vm.state.value.session?.exercises?.first()?.sets?.first()?.status == SetStatus.COMPLETED }
        val before = vm.state.value.session!!
        compose.onNodeWithTag("complete_${set.id}").performClick()
        await { vm.state.value.session?.exercises?.first()?.sets?.first()?.status == SetStatus.PENDING }
        assertEquals(before.restEndsAt, vm.state.value.session!!.restEndsAt)
        await { compose.onAllNodesWithText("Desfazer").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Desfazer").performClick()
        await { vm.state.value.pendingWrites == 0 && vm.state.value.session?.exercises?.first()?.sets?.first()?.status == SetStatus.COMPLETED }
        assertEquals(before, vm.state.value.session)
    }
    @Test fun discardRequiresConfirmationAndDoesNotSaveTheSession() {
        compose.onNodeWithText("Finalizar").performClick()
        compose.onNodeWithTag("finish_pending_details").assertDoesNotExist()
        val details = compose.onNodeWithTag("finish_pending_toggle")
        details.performClick()
        compose.onNodeWithTag("finish_pending_details").assertExists()
        details.performClick()
        compose.onNodeWithTag("finish_pending_details").assertDoesNotExist()
        compose.onNodeWithTag("discard_workout").performScrollTo().performClick()
        compose.onNodeWithTag("cancel_discard_workout").performClick()
        assertNotNull(runBlocking { sessions.getSession(active.id) })
        compose.onNodeWithTag("discard_workout").performScrollTo().performClick()
        compose.onNodeWithText("Descartar treino").performClick()
        await { vm.state.value.discarded }
        assertNull(runBlocking { sessions.getSession(active.id) })
        assertNotNull(runBlocking { sessions.getSession(BackupFixture.id(12)) })
        assertNotNull(runBlocking { RoomProgramRepository(db).getProgram(BackupFixture.id(1)) })
    }
    @Test fun aHeldAdjustmentRepeatsAndStopsAfterRelease() {
        val set = active.exercises.first().sets.first()
        compose.onNodeWithTag("weight_${set.id}").performTextReplacement("10")
        val plus = compose.onNodeWithContentDescription("Alterar peso em +1 kg")
        plus.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(850)
        plus.performTouchInput { up() }
        await { vm.state.value.pendingWrites == 0 }
        val value = runBlocking { sessions.getSession(active.id)!! }.exercises.first().sets.first().weightKg!!
        assertTrue("A hold must apply more than one step: $value", value >= 12.0)
        compose.mainClock.advanceTimeBy(500)
        await { vm.state.value.pendingWrites == 0 }
        assertEquals(value, runBlocking { sessions.getSession(active.id)!! }.exercises.first().sets.first().weightKg!!, 0.0)
    }
}
