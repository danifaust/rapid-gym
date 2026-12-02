package br.com.treino.ui

import android.app.Application
import android.net.Uri
import android.os.Looper
import br.com.treino.ui.theme.TreinoTheme as MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.WorkoutCommandQueue
import br.com.treino.importexport.BackupFixture
import br.com.treino.importexport.backup.*
import br.com.treino.ui.data.*
import br.com.treino.ui.programs.*
import br.com.treino.ui.workout.*
import java.io.File
import java.time.Clock
import java.time.ZoneOffset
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
class MaintenanceUiTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var db: TreinoDatabase
    private val settings = TestSettings()
    private val clock = Clock.fixed(BackupFixture.at, ZoneOffset.UTC)
    private lateinit var data: RoomDataMaintenance
    private lateinit var sessions: RoomSessionRepository
    private lateinit var scope: CoroutineScope
    private lateinit var writer: WorkoutCommandQueue
    private val store = ViewModelStore()
    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), TreinoDatabase::class.java).build()
        data = RoomDataMaintenance(db, settings, clock)
        sessions = RoomSessionRepository(db, clock)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        writer = WorkoutCommandQueue(scope)
    }
    @After fun close() = runBlocking<Unit> { store.clear(); scope.cancel(); scope.coroutineContext.job.join(); db.close() }
    private fun model(): DataManagementViewModel = DataManagementViewModel(data, sessions, AndroidBackupFiles(ApplicationProvider.getApplicationContext()), writer).also { store.put("data", it) }
    private fun content(vm: DataManagementViewModel) {
        compose.setContent { MaterialTheme {
            val state by vm.state.collectAsState()
            DataManagementContent(state, {}, vm::prepareExport, {}, vm::dismissPreview, vm::restore, vm::clearHistory, vm::retrySettings)
        } }
    }
    private fun await(condition: () -> Boolean) { compose.waitUntil(10_000) { Shadows.shadowOf(Looper.getMainLooper()).idle(); condition() } }
    @Test fun backupFilePreviewNeverChangesDataUntilTheSecondConfirmation() {
        runBlocking { data.restore(data.preview(BackupFixture.document())) }
        val original = runBlocking { data.export() }
        val changed = original.copy(programs = original.programs.map { it.copy(name = "Programa restaurado") })
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val file = File(context.cacheDir, "test-backup.json").apply { writeText(BackupCodec.encode(changed)) }
        val vm = model()
        content(vm)
        vm.readPreview(Uri.fromFile(file))
        await { vm.state.value.preview != null && !vm.state.value.busy }
        assertEquals(original, runBlocking { data.export() })
        compose.onNodeWithTag("confirm_backup_preview").performScrollTo().performClick()
        assertEquals(original, runBlocking { data.export() })
        compose.onNode(hasText("Cancelar") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(original, runBlocking { data.export() })
        compose.onNodeWithTag("confirm_backup_preview").performClick()
        compose.onNode(hasText("Restaurar estes dados") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        await { vm.state.value.restored && !vm.state.value.busy }
        assertEquals(changed, runBlocking { data.export() })
        file.delete()
    }
    @Test fun clearingHistoryRequiresConfirmationAndPreservesTheActiveWorkout() {
        runBlocking { data.restore(data.preview(BackupFixture.document(true))) }
        val active = runBlocking { sessions.getSession(BackupFixture.id(19)) }
        val vm = model(); content(vm)
        await { vm.state.value.finishedIds.isNotEmpty() }
        compose.onNodeWithTag("clear_history").performScrollTo().performClick()
        assertNotNull(runBlocking { sessions.getSession(BackupFixture.id(12)) })
        compose.onNodeWithText("Cancelar").performClick()
        assertNotNull(runBlocking { sessions.getSession(BackupFixture.id(12)) })
        compose.onNodeWithTag("clear_history").performClick()
        compose.onNodeWithText("Excluir").performClick()
        await { vm.state.value.deleted == 1 && !vm.state.value.busy }
        assertNull(runBlocking { sessions.getSession(BackupFixture.id(12)) })
        assertEquals(active, runBlocking { sessions.getSession(BackupFixture.id(19)) })
        compose.onNodeWithTag("clear_history").assertIsNotEnabled()
    }
    @Test fun restoreButtonIsBlockedWhileALocalWorkoutIsActive() {
        runBlocking { data.restore(data.preview(BackupFixture.document(true))) }
        val before = runBlocking { data.export() }
        val preview = runBlocking { data.preview(BackupFixture.document()) }
        compose.setContent { MaterialTheme { DataManagementContent(DataManagementState(preview = preview), {}, {}, {}, {}, {}, {}, {}) } }
        compose.onNodeWithTag("confirm_backup_preview").performScrollTo().assertIsNotEnabled()
        assertEquals(before, runBlocking { data.export() })
    }
    @Test fun textImportUsesTheSameReviewBeforeWriting() {
        val programs = TestPrograms(); val exercises = TestExercises()
        val vm = ImportViewModel(programs, exercises, br.com.treino.importexport.AndroidProgramFiles(ApplicationProvider.getApplicationContext()), false)
        store.put("import", vm)
        compose.setContent { MaterialTheme { ImportContent(vm, {}, {}) } }
        compose.onNodeWithTag("import_json").performTextInput("Treino A\nSupino 3x6-10 60s\nEsteira 10min")
        compose.onNodeWithTag("preview_import").performScrollTo().performClick()
        await { vm.state.value.plan != null }
        assertTrue(programs.rows.value.isEmpty())
        compose.onNodeWithTag("confirm_import").assertIsDisplayed().performClick()
        await { programs.rows.value.isNotEmpty() }
        assertEquals(2, programs.rows.value.single().workouts.single().exercises.size)
    }
}
