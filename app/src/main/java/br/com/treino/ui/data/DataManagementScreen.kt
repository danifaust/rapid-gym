package br.com.treino.ui.data

import br.com.treino.ui.components.TreinoButton as Button
import br.com.treino.ui.components.TreinoOutlinedButton as OutlinedButton

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import br.com.treino.AppContainer
import br.com.treino.R
import br.com.treino.importexport.backup.AutomaticBackupState
import br.com.treino.importexport.backup.BackupSchedule
import br.com.treino.ui.components.*
import br.com.treino.ui.history.historyDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun DataManagementScreen(container: AppContainer, onBack: () -> Unit, onRestored: () -> Unit) {
    val vm: DataManagementViewModel = viewModel(factory = simpleViewModelFactory {
        DataManagementViewModel(container.maintenance, container.sessions, container.backupFiles, container.workoutWrites)
    })
    val state by vm.state.collectAsStateWithLifecycle()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json"), vm::writeExport)
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), vm::readPreview)
    val automatic by container.automaticBackups.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var automaticError by remember { mutableStateOf(false) }
    fun updateBackup(action: suspend () -> Unit) {
        scope.launch {
            automaticError = false
            try { action() } catch (error: Exception) {
                if (error is CancellationException) throw error
                automaticError = true
            }
        }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) updateBackup { container.automaticBackups.chooseFolder(uri) }
    }
    LaunchedEffect(state.exportText) {
        if (state.exportText != null) export.launch("treino-backup-${java.time.LocalDate.now()}.json")
    }
    LaunchedEffect(state.restored) { if (state.restored) onRestored() }
    DataManagementContent(state, onBack, vm::prepareExport, { restore.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
        vm::dismissPreview, vm::restore, vm::clearHistory, vm::retrySettings) {
        AutomaticBackupControls(automatic, automaticError, state.busy, { folderPicker.launch(automatic.folder) }) { schedule, enabled ->
            updateBackup { container.automaticBackups.setEnabled(schedule, enabled) }
        }
    }
}

@Composable
internal fun DataManagementContent(state: DataManagementState, onBack: () -> Unit, onExport: () -> Unit, onChooseRestore: () -> Unit,
    onDismiss: () -> Unit, onRestore: () -> Unit, onClear: (Set<UUID>) -> Unit, onRetrySettings: () -> Unit,
    automaticBackupControls: @Composable () -> Unit = {},
) {
    var clearIds by remember { mutableStateOf<Set<UUID>?>(null) }
    var confirmingRestore by remember { mutableStateOf(false) }
    BackHandler(enabled = state.busy) { }
    EditorFrame(stringResource(R.string.manage_data), { if (!state.busy) onBack() }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.backup_description))
            Text(if (state.lastBackupAt != null) stringResource(R.string.ficha_last_backup, historyDate(state.lastBackupAt)) else stringResource(R.string.ficha_no_backup), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onExport, enabled = !state.busy, modifier = Modifier.fillMaxWidth().testTag("export_backup")) { Text(stringResource(R.string.backup_export)) }
            OutlinedButton(onClick = onChooseRestore, enabled = !state.busy && !state.active, modifier = Modifier.fillMaxWidth().testTag("choose_backup")) { Text(stringResource(R.string.backup_restore)) }
            if (state.active) Text(stringResource(R.string.backup_active_block), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.backup_storage_hint), style = MaterialTheme.typography.bodySmall)
            ErrorText(state.error)
            state.message?.let { Text(stringResource(it)) }
            state.deleted?.let { Text(pluralStringResource(R.plurals.history_deleted_count, it, it)) }
            if (state.settingsPending) Button(onClick = onRetrySettings, enabled = !state.busy) { Text(stringResource(R.string.backup_retry_settings)) }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.preview == null) automaticBackupControls()
            state.preview?.let { preview ->
                HorizontalDivider()
                val document = preview.document
                Text(stringResource(R.string.backup_preview), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.backup_created, historyDate(document.createdAt)))
                Text(stringResource(R.string.backup_counts, document.programs.size, document.exercises.size, document.sessions.count { it.finishedAt != null }))
                if (document.sessions.any { it.finishedAt == null }) Text(stringResource(R.string.backup_includes_active))
                Text(stringResource(R.string.backup_local_counts, preview.localPrograms, preview.localSessions))
                Text(stringResource(R.string.backup_replaces_all), color = MaterialTheme.colorScheme.error)
                if (preview.localActive) Text(stringResource(R.string.backup_active_block), color = MaterialTheme.colorScheme.error)
                Button(onClick = { confirmingRestore = true }, enabled = !state.busy && !preview.localActive,
                    modifier = Modifier.fillMaxWidth().testTag("confirm_backup_preview")) { Text(stringResource(R.string.backup_apply)) }
                TextButton(onClick = onDismiss, enabled = !state.busy) { Text(stringResource(R.string.cancel)) }
            }
            HorizontalDivider(Modifier.padding(top = 12.dp))
            Text(stringResource(R.string.clear_history), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.clear_history_description))
            androidx.compose.material3.OutlinedButton(onClick = { clearIds = state.finishedIds.toSet() }, enabled = !state.busy && state.finishedIds.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().testTag("clear_history"), colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.clear_history)) }
        }
    }
    clearIds?.let { ids -> AlertDialog(onDismissRequest = { clearIds = null }, title = { Text(stringResource(R.string.clear_history)) },
        text = { Text(pluralStringResource(R.plurals.clear_history_confirmation, ids.size, ids.size)) },
        confirmButton = { androidx.compose.material3.Button(onClick = { clearIds = null; onClear(ids) }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = { clearIds = null }) { Text(stringResource(R.string.cancel)) } }) }
    if (confirmingRestore) AlertDialog(onDismissRequest = { confirmingRestore = false },
        icon = { FichaIcon(R.drawable.ficha_warning, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(R.string.backup_apply)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.backup_replaces_all))
            state.preview?.document?.let { Text(stringResource(R.string.backup_counts, it.programs.size, it.exercises.size, it.sessions.count { s -> s.finishedAt != null })) }
            TextButton(onClick = { confirmingRestore = false; onExport() }) { Text(stringResource(R.string.ficha_backup_before)) }
        } },
        confirmButton = { androidx.compose.material3.Button(onClick = { confirmingRestore = false; onRestore() },
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text(stringResource(R.string.backup_apply)) } },
        dismissButton = { TextButton(onClick = { confirmingRestore = false }) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun AutomaticBackupControls(state: AutomaticBackupState, error: Boolean, busy: Boolean,
    onChooseFolder: () -> Unit, onToggle: (BackupSchedule, Boolean) -> Unit) {
    HorizontalDivider(Modifier.padding(top = 12.dp))
    Text(stringResource(R.string.automatic_backup_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.automatic_backup_explainer), style = MaterialTheme.typography.bodySmall)
    state.folderName?.let { Text(stringResource(R.string.automatic_backup_folder, it)) }
    OutlinedButton(onChooseFolder, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(if (state.folder == null) R.string.automatic_backup_choose_folder else R.string.automatic_backup_change_folder))
    }
    BackupSchedule.entries.forEach { schedule ->
        val enabled = state.enabled(schedule)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(enabled, enabled = !busy && state.folder != null, role = Role.Switch) { onToggle(schedule, it) },
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(if (schedule == BackupSchedule.DAILY) R.string.automatic_backup_daily else R.string.automatic_backup_after_workout),
                Modifier.weight(1f))
            Switch(enabled, onCheckedChange = null, enabled = !busy && state.folder != null)
        }
    }
    state.lastBackupAt?.let { Text(stringResource(R.string.automatic_backup_last, historyDate(it))) }
    if (error || state.failed) ErrorText(R.string.automatic_backup_failed)
}
