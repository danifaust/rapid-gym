package br.com.treino.ui.programs

import br.com.treino.ui.components.TreinoButton as Button
import br.com.treino.ui.components.TreinoOutlinedButton as OutlinedButton

import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import br.com.treino.AppContainer
import br.com.treino.R
import br.com.treino.ui.components.*
import java.util.UUID

@Composable
fun ImportScreen(container: AppContainer, example: Boolean, onBack: () -> Unit, onImported: (UUID) -> Unit) {
    val context=LocalContext.current.applicationContext
    val vm: ImportViewModel = viewModel(factory = simpleViewModelFactory {
        ImportViewModel(container.programs, container.exercises, container.programFiles, example) {br.com.treino.ui.guides.GuideCatalog.importAliases(context)}
    })
    ImportContent(vm, onBack, onImported)
}

@Composable
internal fun ImportContent(vm: ImportViewModel, onBack: () -> Unit, onImported: (UUID) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::readFile) }
    BackHandler(enabled = state.busy) {}
    LaunchedEffect(state.importedId) { state.importedId?.let(onImported) }
    EditorFrame(stringResource(R.string.import_program), onBack = { if (!state.busy) onBack() }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { open.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, enabled = !state.busy,modifier=Modifier.weight(1f).fillMaxHeight()) { Text(stringResource(R.string.choose_file)) }
                        OutlinedButton(onClick = {
                            val clip = clipboard.primaryClip
                            vm.setInput(if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(context).toString() else "")
                        }, enabled = !state.busy,modifier=Modifier.weight(1f).fillMaxHeight()) { Text(stringResource(R.string.paste_json)) }
                    }
                }
                if (state.plan == null) item {
                    Text(stringResource(R.string.import_help_intro),style=MaterialTheme.typography.bodyMedium)
                    ImportHelpActions()
                }
                if (state.plan == null) item {
                    OutlinedTextField(state.input, vm::setInput, Modifier.fillMaxWidth().testTag("import_json"),
                        label = { Text(stringResource(R.string.program_json)) }, minLines = 6, maxLines = 12, enabled = !state.busy)
                    Text(stringResource(R.string.text_import_hint), style = MaterialTheme.typography.bodySmall)
                    Button(onClick = vm::preview, enabled = !state.busy && state.input.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().testTag("preview_import")) { Text(stringResource(R.string.preview_import)) }
                }
                item {
                    ErrorText(state.error)
                    if (state.error != null && state.location.isNotEmpty()) Text(stringResource(R.string.import_error_location, state.location), style = MaterialTheme.typography.bodySmall)
                }
                state.plan?.let { plan ->
                    item {
                        Text(plan.program.name, style = MaterialTheme.typography.headlineSmall)
                        if (plan.program.description.isNotBlank()) Text(plan.program.description)
                        Text(pluralStringResource(R.plurals.workout_count, plan.program.workouts.size, plan.program.workouts.size))
                        val exerciseCount = plan.program.workouts.sumOf { it.exercises.size }
                        Text(pluralStringResource(R.plurals.exercise_count, exerciseCount, exerciseCount))
                        val matched = state.choices.values.count { it != null }
                        val new = state.choices.values.count { it == null }
                        Text(stringResource(R.string.import_match_counts,
                            pluralStringResource(R.plurals.matched_exercise_count, matched, matched),
                            pluralStringResource(R.plurals.new_exercise_count, new, new)))
                        Text(stringResource(R.string.preview_no_changes), style = MaterialTheme.typography.bodySmall)
                    }
                    plan.program.workouts.forEach { workout -> item {
                        Text(workout.name, style = MaterialTheme.typography.titleMedium)
                        workout.exercises.forEach { Text(it.exercise.name, style = MaterialTheme.typography.bodySmall) }
                    } }
                    plan.entries.forEachIndexed { index, entry -> item(key = "match-$index") {
                        HorizontalDivider()
                        Text(entry.exercise.name, style = MaterialTheme.typography.titleMedium)
                        if (entry.exercise.equipment.isNotBlank()) Text(entry.exercise.equipment)
                        if (entry.match.automatic != null) Text(stringResource(R.string.exact_match), style = MaterialTheme.typography.labelMedium)
                        else if (entry.match.ambiguous) Text(stringResource(R.string.ambiguous_matches), style = MaterialTheme.typography.labelMedium)
                        else if (entry.match.candidates.isNotEmpty()) Text(stringResource(R.string.suggested_matches), style = MaterialTheme.typography.labelMedium)
                        ImportChoice(stringResource(R.string.create_new_exercise), state.choices[index] == null, !state.busy) { vm.select(index, null) }
                        entry.match.candidates.forEach { candidate ->
                            ImportChoice(stringResource(R.string.use_existing_exercise, candidate.displayName, candidate.equipment),
                                state.choices[index] == candidate.id, !state.busy) { vm.select(index, candidate.id) }
                        }
                    } }
                    item {
                        TextButton(onClick = { vm.setInput(state.input) }, enabled = !state.busy) { Text(stringResource(R.string.edit_json)) }
                        TextButton(onClick = vm::preview, enabled = !state.busy) { Text(stringResource(R.string.refresh_preview)) }
                    }
                }
            }
            if (state.plan != null) Button(onClick = vm::confirm, enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("confirm_import")) { Text(stringResource(R.string.confirm_import)) }
        }
    }
}

@Composable
private fun ImportChoice(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, enabled, role = Role.RadioButton, onClick = onClick).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = null, enabled = enabled)
        Text(label, Modifier.padding(start = 8.dp))
    }
}
