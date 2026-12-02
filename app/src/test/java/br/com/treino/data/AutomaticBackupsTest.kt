package br.com.treino.data

import android.app.Application
import android.app.job.JobScheduler
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.RoomDataMaintenance
import br.com.treino.data.repository.RoomSessionRepository
import br.com.treino.importexport.BackupFixture
import br.com.treino.importexport.backup.AndroidBackupFiles
import br.com.treino.importexport.backup.AutomaticBackups
import br.com.treino.importexport.backup.BackupCodec
import br.com.treino.importexport.backup.BackupSchedule
import br.com.treino.ui.TestSettings
import java.io.File
import java.io.FileNotFoundException
import java.time.Clock
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class AutomaticBackupsTest {
    private lateinit var database: TreinoDatabase
    private lateinit var manager: AutomaticBackups
    private lateinit var sessions: RoomSessionRepository
    private lateinit var provider: BackupFolderProvider
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val scheduler get() = context.getSystemService(JobScheduler::class.java)

    @Before fun setUp() = runBlocking {
        val clock = Clock.fixed(BackupFixture.at, ZoneOffset.UTC)
        val settings = TestSettings()
        database = Room.inMemoryDatabaseBuilder(context, TreinoDatabase::class.java).build()
        val maintenance = RoomDataMaintenance(database, settings, clock)
        maintenance.restore(maintenance.preview(BackupFixture.document()))
        sessions = RoomSessionRepository(database, clock, settings)
        provider = Robolectric.setupContentProvider(BackupFolderProvider::class.java, "backup.test")
        manager = AutomaticBackups(context, maintenance, AndroidBackupFiles(context))
    }

    @After fun tearDown() { database.close() }

    @Test fun jobsAreOptInAndDailySchedulePersistsAcrossRestart() = runBlocking {
        manager.afterWorkout()
        assertTrue(scheduler.allPendingJobs.isEmpty())
        manager.chooseFolder(folder)
        manager.setEnabled(BackupSchedule.AFTER_WORKOUT, true)
        manager.afterWorkout()
        val after = requireNotNull(scheduler.getPendingJob(BackupSchedule.AFTER_WORKOUT.jobId))
        assertTrue(after.isPersisted)
        assertFalse(after.isPeriodic)
        manager.setEnabled(BackupSchedule.DAILY, true)
        val daily = requireNotNull(scheduler.getPendingJob(BackupSchedule.DAILY.jobId))
        assertTrue(daily.isPersisted)
        assertTrue(daily.isPeriodic)
        assertEquals(TimeUnit.DAYS.toMillis(1), daily.intervalMillis)
        manager.setEnabled(BackupSchedule.AFTER_WORKOUT, false)
        assertNull(scheduler.getPendingJob(BackupSchedule.AFTER_WORKOUT.jobId))
        assertNotNull(scheduler.getPendingJob(BackupSchedule.DAILY.jobId))
    }

    @Test fun storesRestorableCopiesAndKeepsPreviousBackupIfNewWriteFails() = runBlocking {
        manager.chooseFolder(folder)
        manager.setEnabled(BackupSchedule.AFTER_WORKOUT, true)
        manager.setEnabled(BackupSchedule.DAILY, true)
        val active = sessions.startSession(BackupFixture.id(2))
        sessions.finishSession(active)
        assertFalse(manager.run(BackupSchedule.AFTER_WORKOUT))
        val first = provider.documents.values.single()
        assertNotNull(BackupCodec.decode(first.readText()).sessions.single { it.id == active }.finishedAt)
        provider.failWrites = true
        assertTrue(manager.run(BackupSchedule.AFTER_WORKOUT))
        assertTrue(manager.state.value.failed)
        assertEquals(listOf(first), provider.documents.values.toList())
        provider.failWrites = false
        assertFalse(manager.run(BackupSchedule.AFTER_WORKOUT))
        assertFalse(first.exists())
        assertFalse(manager.run(BackupSchedule.DAILY))
        assertEquals(2, provider.documents.size)
        assertNotNull(manager.state.value.lastBackupAt)
    }

    private val folder = Uri.parse("content://backup.test/tree/folder")
}

class BackupFolderProvider : ContentProvider() {
    val documents = mutableMapOf<Uri, File>()
    var failWrites = false

    override fun onCreate() = true
    override fun getType(uri: Uri) = "application/json"
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): Cursor =
        MatrixCursor(arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)).apply { addRow(arrayOf("Backups")) }

    @Suppress("DEPRECATION")
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val parent = extras?.getParcelable<Uri>("uri") ?: return null
        return when (method) {
            "android:createDocument" -> {
                val destination = DocumentsContract.buildDocumentUriUsingTree(parent, extras.getString("_display_name"))
                documents[destination] = File.createTempFile("backup-test", ".json", context!!.cacheDir)
                Bundle().apply { putParcelable("uri", destination) }
            }
            "android:deleteDocument" -> Bundle().also { documents.remove(parent)?.delete() }
            else -> super.call(method, arg, extras)
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (failWrites && mode.contains('w')) throw FileNotFoundException("Simulated write failure")
        val file = documents[uri] ?: throw FileNotFoundException()
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }
}
