package br.com.treino.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.domain.model.*
import br.com.treino.domain.repository.SettingsRepository
import br.com.treino.importexport.BackupFixture
import br.com.treino.importexport.backup.*
import br.com.treino.ui.TestSettings
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.ZoneOffset
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class DataMaintenanceTest {
    private lateinit var db: TreinoDatabase
    private val settings = TestSettings()
    private val clock = Clock.fixed(BackupFixture.at, ZoneOffset.UTC)
    private lateinit var maintenance: RoomDataMaintenance
    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), TreinoDatabase::class.java).build()
        maintenance = RoomDataMaintenance(db, settings, clock)
    }
    @After fun close() { db.close() }
    private suspend fun seed(active: Boolean = false): BackupDocument {
        val document = BackupFixture.document(active)
        maintenance.restore(maintenance.preview(document))
        return document
    }
    @Test fun backupRestorePreservesHistoryAliasesSettingsActiveTimerAndPerFieldEdits() = runBlocking {
        val document = seed(true)
        assertEquals(document, maintenance.export())
        val before = RoomSessionRepository(db, clock).getSession(BackupFixture.id(12))
        val sessions = RoomSessionRepository(db, clock)
        sessions.editSet(BackupFixture.id(21), SetValueEdit.Weight(15.0))
        val active = sessions.getSession(BackupFixture.id(19))!!
        assertEquals(listOf(15.0, 22.5, 22.5), active.exercises.single().sets.map { it.weightKg })
        assertEquals(listOf(10, null, null), active.exercises.single().sets.map { it.reps })
        assertEquals(BackupFixture.at.plusSeconds(60), active.restEndsAt)
        assertEquals(before, sessions.getSession(BackupFixture.id(12)))
        assertEquals(document.settings.model(), settings.settings.first())
        assertEquals("Bench", RoomExerciseRepository(db).getExercise(BackupFixture.id(3))!!.aliases.single().alias)
    }
    @Test fun clearingSelectedHistoryNeverDeletesAnActiveWorkoutOrTemplates() = runBlocking {
        val document = seed(true)
        val sessions = RoomSessionRepository(db, clock)
        val before = sessions.getSession(BackupFixture.id(19))
        assertEquals(1, maintenance.deleteFinished(setOf(BackupFixture.id(12), BackupFixture.id(19), BackupFixture.id(999))))
        assertNull(sessions.getSession(BackupFixture.id(12)))
        assertEquals(before, sessions.getSession(BackupFixture.id(19)))
        assertEquals(document.programs.single().model(), RoomProgramRepository(db).getProgram(BackupFixture.id(1)))
        assertEquals(document.settings.model(), settings.settings.first())
        assertNull(sessions.getPreviousExercise(BackupFixture.id(3), BackupFixture.id(19)))
    }
    @Test fun restoreRefusesLocalActiveWorkoutAndStalePreview() = runBlocking {
        seed()
        val backup = maintenance.export()
        val preview = maintenance.preview(backup)
        RoomSessionRepository(db, clock).startSession(BackupFixture.id(2))
        try { maintenance.restore(preview); fail() } catch (e: BackupException) { assertEquals(BackupIssue.ACTIVE_WORKOUT, e.issue) }
        RoomSessionRepository(db, clock).finishSession(RoomSessionRepository(db, clock).observeActiveSession().first()!!.id)
        try { maintenance.restore(preview); fail() } catch (e: BackupException) { assertEquals(BackupIssue.CHANGED, e.issue) }
        assertEquals(2, maintenance.export().sessions.size)
    }
    @Test fun sqliteFailureRollsBackTheEntireReplacementAndKeepsSettings() = runBlocking {
        seed()
        val before = maintenance.export()
        val replacement = before.copy(programs = before.programs.map { it.copy(name = "Changed") }, settings = BackupSettings(false, false, "KG", "LIGHT"))
        val preview = maintenance.preview(replacement)
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_restore BEFORE INSERT ON set_logs BEGIN SELECT RAISE(ABORT, 'test failure'); END")
        try { maintenance.restore(preview); fail() } catch (_: android.database.sqlite.SQLiteException) { }
        assertEquals(before, maintenance.export())
        assertEquals(before.settings.model(), settings.settings.first())
        assertNull(db.maintenance().pendingSettings())
    }
    @Test fun invalidBackupCannotChangeAnyExistingData() = runBlocking {
        seed()
        val before = maintenance.export()
        val invalid = before.copy(exercises = emptyList())
        try { maintenance.preview(invalid); fail() } catch (_: BackupException) { }
        assertEquals(before, maintenance.export())
    }
    @Test fun expiredRestDeadlineInRestoredActiveWorkoutIsClearedWithoutAnAlert() = runBlocking {
        val b = BackupFixture.document(true)
        val expired = b.copy(sessions = b.sessions.map { if (it.finishedAt == null) it.copy(restEndsAt = BackupFixture.at.minusSeconds(1)) else it })
        maintenance.restore(maintenance.preview(expired))
        assertNull(RoomSessionRepository(db, clock).getSession(BackupFixture.id(19))!!.restEndsAt)
    }
    @Test fun committedRestoreSettingsAreRecoveredAfterDatabaseReopen() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "restore-journal-${System.nanoTime()}.db")
        var disk = Room.databaseBuilder(context, TreinoDatabase::class.java, file.absolutePath).build()
        var failing = true
        val preferences = object : SettingsRepository by settings {
            override suspend fun replaceAll(settings: AppSettings) {
                if (failing) throw IOException("test failure")
                this@DataMaintenanceTest.settings.replaceAll(settings)
            }
        }
        try {
            var service = RoomDataMaintenance(disk, preferences, clock)
            val source = BackupFixture.document(true)
            val document = source.copy(settings = source.settings.copy(restTimerEnabled = false))
            try { service.restore(service.preview(document)); fail() } catch (e: BackupException) { assertEquals(BackupIssue.SETTINGS_PENDING, e.issue) }
            assertNotNull(disk.maintenance().pendingSettings())
            disk.close()
            disk = Room.databaseBuilder(context, TreinoDatabase::class.java, file.absolutePath).build()
            service = RoomDataMaintenance(disk, preferences, clock)
            failing = false
            service.recoverSettings()
            assertEquals(document.settings.model(), settings.settings.first())
            assertNull(disk.maintenance().pendingSettings())
            assertEquals(document, service.export())
            val reopened = RoomSessionRepository(disk, clock)
            reopened.editSet(BackupFixture.id(21), SetValueEdit.Weight(17.0))
            assertEquals(listOf(17.0, 22.5, 22.5), reopened.getSession(BackupFixture.id(19))!!.exercises.single().sets.map { it.weightKg })
        } finally { disk.close(); file.delete() }
    }
}
