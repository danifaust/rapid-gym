package br.com.treino.ui.data

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.treino.R
import br.com.treino.data.repository.RoomDataMaintenance
import br.com.treino.data.repository.RestorePreview
import br.com.treino.domain.repository.SessionRepository
import br.com.treino.domain.usecase.WorkoutCommandQueue
import br.com.treino.importexport.backup.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class DataManagementState(val busy: Boolean = false, val error: Int? = null, val message: Int? = null,
    val exportText: String? = null, val preview: RestorePreview? = null, val finishedIds: Set<UUID> = emptySet(),
    val deleted: Int? = null, val restored: Boolean = false, val settingsPending: Boolean = false, val active: Boolean = false, val lastBackupAt: java.time.Instant? = null)

class DataManagementViewModel(private val maintenance: RoomDataMaintenance, sessions: SessionRepository,
    private val files: AndroidBackupFiles, private val writes: WorkoutCommandQueue) : ViewModel() {
    private val _state = MutableStateFlow(DataManagementState(lastBackupAt = files.lastBackupAt()))
    val state = _state.asStateFlow()
    init { viewModelScope.launch { sessions.observeSessions().collect { sessions ->
        _state.update { it.copy(active = sessions.any { s -> s.finishedAt == null }, finishedIds = sessions.filter { s -> s.finishedAt != null }.map { s -> s.id }.toSet()) }
    } } }
    init { viewModelScope.launch {
        if (maintenance.hasPendingSettings()) _state.update { it.copy(settingsPending = true, error = R.string.backup_settings_pending) }
    } }
    fun prepareExport() = work {
        val document = writes.submit { maintenance.export() }.await()
        val text = withContext(Dispatchers.Default) { BackupCodec.encode(document) }
        _state.update { it.copy(exportText = text) }
    }
    fun writeExport(uri: Uri?) {
        val text = _state.value.exportText ?: return
        _state.update { it.copy(exportText = null) }
        if (uri != null) work { files.write(uri, text); _state.update { it.copy(message = R.string.backup_exported, lastBackupAt = files.lastBackupAt()) } }
    }
    fun readPreview(uri: Uri?) {
        if (uri == null) return
        work {
            _state.update { it.copy(preview = null) }
            val document = files.read(uri)
            val preview = writes.submit { maintenance.preview(document) }.await()
            _state.update { it.copy(preview = preview) }
        }
    }
    fun dismissPreview() { if (!_state.value.busy) _state.update { it.copy(preview = null) } }
    fun restore() {
        val preview = _state.value.preview ?: return
        work {
            writes.submit { maintenance.restore(preview) }.await()
            _state.update { it.copy(restored = true, preview = null) }
        }
    }
    fun retrySettings() = work {
        writes.submit { maintenance.recoverSettings() }.await()
        _state.update { it.copy(settingsPending = false, restored = true) }
    }
    fun clearHistory(ids: Set<UUID>) = work {
        val count = writes.submit { maintenance.deleteFinished(ids) }.await()
        _state.update { it.copy(deleted = count, preview = null) }
    }
    private fun work(action: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, message = null, deleted = null) }
        viewModelScope.launch {
            try { action() }
            catch (e: Exception) {
                if (e is CancellationException) throw e
                val issue = (e as? BackupException)?.issue
                val resource = when (issue) {
                    BackupIssue.TOO_LARGE -> R.string.backup_too_large
                    BackupIssue.UNSUPPORTED -> R.string.backup_unsupported
                    BackupIssue.INVALID -> R.string.backup_invalid
                    BackupIssue.ACTIVE_WORKOUT -> R.string.backup_active_block
                    BackupIssue.CHANGED -> R.string.backup_changed
                    BackupIssue.SETTINGS_PENDING -> R.string.backup_settings_pending
                    null -> R.string.backup_io_error
                }
                _state.update { it.copy(error = resource, settingsPending = issue == BackupIssue.SETTINGS_PENDING) }
            } finally { _state.update { it.copy(busy = false) } }
        }
    }
}
