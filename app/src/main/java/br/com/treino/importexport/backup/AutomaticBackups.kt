package br.com.treino.importexport.backup

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import br.com.treino.data.repository.RoomDataMaintenance
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class BackupSchedule(val jobId: Int, val suffix: String) {
    AFTER_WORKOUT(7010, "workout"),
    DAILY(7011, "daily"),
}

data class AutomaticBackupState(
    val folder: Uri? = null,
    val folderName: String? = null,
    val afterWorkout: Boolean = false,
    val daily: Boolean = false,
    val lastBackupAt: Instant? = null,
    val failed: Boolean = false,
) {
    fun enabled(schedule: BackupSchedule) = if (schedule == BackupSchedule.DAILY) daily else afterWorkout
}

class AutomaticBackups(
    private val context: Context,
    private val maintenance: RoomDataMaintenance,
    private val files: AndroidBackupFiles,
) {
    private val storage = context.getSharedPreferences("automatic_backups", Context.MODE_PRIVATE)
    private val resolver get() = context.contentResolver
    private val jobs get() = context.getSystemService(JobScheduler::class.java)
    private val mutex = Mutex()
    private val current = MutableStateFlow(load())
    val state = current.asStateFlow()

    init { ensureDaily() }

    suspend fun chooseFolder(folder: Uri) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val old = current.value.folder
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            resolver.takePersistableUriPermission(folder, flags)
            val label = runCatching {
                resolver.query(folder.documentUri(), arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull()
            val edit = storage.edit().putString("folder", folder.toString()).putString("folder_name", label).putBoolean("failed", false)
            if (old != folder) {
                BackupSchedule.entries.forEach { edit.remove(it.suffix) }
                edit.remove("last_at")
            }
            check(edit.commit())
            refresh()
            if (old != null && old != folder) runCatching { resolver.releasePersistableUriPermission(old, flags) }
            ensureDaily()
        }
    }

    suspend fun setEnabled(schedule: BackupSchedule, enabled: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (enabled && current.value.folder == null) return@withLock
            check(storage.edit().putBoolean("enabled_${schedule.suffix}", enabled).putBoolean("failed", false).commit())
            refresh()
            if (!enabled) jobs.cancel(schedule.jobId)
            else if (schedule == BackupSchedule.DAILY) ensureDaily()
        }
    }

    fun afterWorkout() {
        if (current.value.folder != null && current.value.afterWorkout) {
            runCatching { schedule(BackupSchedule.AFTER_WORKOUT) }.onFailure { markFailed() }
        }
    }

    /** true asks JobScheduler to retry transient write failures. */
    suspend fun run(occurrence: BackupSchedule): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val folder = current.value.folder?.takeIf { current.value.enabled(occurrence) } ?: return@withLock false
            try {
                val text = BackupCodec.encode(maintenance.export())
                val stamp = Instant.now().toString().replace(':', '-')
                val newCopy = DocumentsContract.createDocument(resolver, folder.documentUri(), "application/json",
                    "rapid-gym-backup-${occurrence.suffix}-$stamp-${UUID.randomUUID().toString().take(8)}.json")
                    ?: throw IOException("Cannot create backup")
                val previous = storage.getString(occurrence.suffix, null)?.let(Uri::parse)
                try {
                    files.write(newCopy, text)
                    check(storage.edit().putString(occurrence.suffix, newCopy.toString())
                        .putString("last_at", Instant.now().toString()).putBoolean("failed", false).commit())
                } catch (error: Exception) {
                    withContext(NonCancellable) { runCatching { DocumentsContract.deleteDocument(resolver, newCopy) } }
                    throw error
                }
                refresh()
                // Only remove a copy created by this slot after its replacement has been saved.
                if (previous != null && previous != newCopy) runCatching { DocumentsContract.deleteDocument(resolver, previous) }
                false
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                markFailed()
                error is IOException
            }
        }
    }

    private fun ensureDaily() {
        if (current.value.daily && jobs.getPendingJob(BackupSchedule.DAILY.jobId) == null) {
            runCatching { schedule(BackupSchedule.DAILY) }.onFailure { markFailed() }
        }
    }

    private fun schedule(occurrence: BackupSchedule) {
        val job = JobInfo.Builder(occurrence.jobId, ComponentName(context, AutomaticBackupJob::class.java))
            .setPersisted(true).setRequiresStorageNotLow(true)
        if (occurrence == BackupSchedule.DAILY) job.setPeriodic(TimeUnit.DAYS.toMillis(1))
        else job.setMinimumLatency(0)
        check(jobs.schedule(job.build()) == JobScheduler.RESULT_SUCCESS)
    }

    private fun markFailed() {
        storage.edit().putBoolean("failed", true).apply()
        refresh()
    }

    private fun refresh() { current.value = load() }

    private fun load() = AutomaticBackupState(
        folder = storage.getString("folder", null)?.let(Uri::parse),
        folderName = storage.getString("folder_name", null),
        afterWorkout = storage.getBoolean("enabled_workout", false),
        daily = storage.getBoolean("enabled_daily", false),
        lastBackupAt = storage.getString("last_at", null)?.let { runCatching { Instant.parse(it) }.getOrNull() },
        failed = storage.getBoolean("failed", false),
    )

    private fun Uri.documentUri() = DocumentsContract.buildDocumentUriUsingTree(this, DocumentsContract.getTreeDocumentId(this))
}
