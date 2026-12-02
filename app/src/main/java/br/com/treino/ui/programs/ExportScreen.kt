package br.com.treino.ui.programs

import br.com.treino.ui.components.TreinoButton as Button
import br.com.treino.ui.components.TreinoOutlinedButton as OutlinedButton

import android.content.Intent
import android.content.ClipboardManager
import android.content.ClipData
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import br.com.treino.AppContainer
import br.com.treino.R
import br.com.treino.importexport.programFileName
import br.com.treino.ui.components.*
import java.util.UUID

@Composable
fun ExportScreen(container: AppContainer, id: UUID, onBack: () -> Unit) {
    val vm: ExportViewModel = viewModel(factory = simpleViewModelFactory {
        ExportViewModel(container.programs, container.exercises, container.programFiles, id)
    })
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val chooser = stringResource(R.string.share_program)
    var showJson by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let(vm::write) }
    EditorFrame(stringResource(R.string.export_program), onBack) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(state.name, style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.program_export_explanation))
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val enabled = !state.busy && state.json.isNotEmpty()
            Button(onClick = { clipboard.setPrimaryClip(ClipData.newPlainText(state.name, state.json)); vm.copied() }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.copy_json)) }
            OutlinedButton(onClick = { save.launch(programFileName(state.name)) }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.save_file)) }
            OutlinedButton(onClick = {
                vm.share { uri ->
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_SUBJECT, state.name)
                        putExtra(Intent.EXTRA_STREAM, uri)
                        clipData = ClipData.newRawUri(state.name, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }, chooser))
                }
            }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.share_program)) }
            state.message?.let { Text(stringResource(it)) }
            TextButton(onClick = { showJson = !showJson }, enabled = enabled) { Text(stringResource(if (showJson) R.string.hide_json else R.string.show_json)) }
            if (showJson) SelectionContainer { Text(state.json, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
