package br.com.treino.ui.workout

import br.com.treino.ui.components.TreinoButton as Button

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.ui.guides.matchesGuideQuery
import br.com.treino.ui.guides.rememberExerciseGuides
import br.com.treino.ui.components.*
import java.util.UUID

enum class ExerciseAction { NOTES, REPLACE, UP, DOWN, REMOVE, REORDER }
internal data class WorkoutDialog(val action: ExerciseAction, val exerciseId: UUID? = null)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkoutActionDialogs(dialog: WorkoutDialog?, session: WorkoutSession?, choices: List<Exercise>,
    onDismiss: () -> Unit, onNotes: (UUID?, String) -> Unit, onReplace: (UUID, UUID, Boolean) -> Unit, onRemove: (UUID) -> Unit) {
    if (dialog == null || session == null) return
    val guides=rememberExerciseGuides()
    val exercise = session.exercises.firstOrNull { it.id == dialog.exerciseId }
    when (dialog.action) {
        ExerciseAction.NOTES -> {
            var notes by remember(dialog) { mutableStateOf(exercise?.notes ?: session.notes) }
            val initial = remember(dialog) { notes }
            var discard by remember(dialog) { mutableStateOf(false) }
            val close = { if (notes != initial) discard = true else onDismiss() }
            ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.notes), style = MaterialTheme.typography.titleLarge)
                    EditorField(notes, { notes = it }, exercise?.exerciseNameSnapshot ?: session.workoutNameSnapshot, singleLine = false,
                        modifier = Modifier.heightIn(max = 240.dp).testTag("session_notes"))
                    TreinoActionButtons(primaryText = stringResource(R.string.save), secondaryText = stringResource(R.string.cancel),
                        onPrimary = { onNotes(dialog.exerciseId, notes); onDismiss() }, onSecondary = close, primaryEnabled = notes.length <= 10_000)
                }
            }
            if (discard) ConfirmDialog(R.string.discard_title, R.string.discard_message, R.string.discard,
                onConfirm = { discard = false; onDismiss() }, onDismiss = { discard = false })
        }
        ExerciseAction.REPLACE -> if (exercise != null) {
            var selected by remember(dialog) { mutableStateOf<UUID?>(null) }
            var future by remember(dialog) { mutableStateOf(false) }
            var query by remember(dialog) { mutableStateOf("") }
            ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f).imePadding().padding(horizontal = 16.dp)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.replace_exercise), style = MaterialTheme.typography.titleLarge)
                        Text(exercise.exerciseNameSnapshot)
                        EditorField(query, { query = it }, stringResource(R.string.search_exercises), imeAction=androidx.compose.ui.text.input.ImeAction.Search)
                        LazyColumn(Modifier.height(180.dp).testTag("replacement_choices")) {
                            items(choices.filter { it.id != exercise.exerciseId && matchesGuideQuery(it,guides[it.id],query) }, key = { it.id }) { choice ->
                                Row(Modifier.fillMaxWidth().clickable { selected = choice.id }, verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected == choice.id, onClick = { selected = choice.id })
                                    Text(choice.displayName, Modifier.weight(1f))
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth().clickable { future = false }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(!future, onClick = { future = false }); Text(stringResource(R.string.replace_today))
                        }
                        Row(Modifier.fillMaxWidth().clickable(enabled = exercise.sourceTemplateId != null) { future = true }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(future, onClick = { future = true }, enabled = exercise.sourceTemplateId != null)
                            Text(stringResource(R.string.replace_future))
                        }
                        Text(stringResource(if (future) R.string.replace_future_hint else R.string.replace_today_hint), style = MaterialTheme.typography.bodySmall)
                        Text(stringResource(R.string.replace_prescription_hint), style = MaterialTheme.typography.bodySmall)
                    }
                    TreinoActionButtons(primaryText = stringResource(R.string.ficha_change), secondaryText = stringResource(R.string.cancel),
                        onPrimary = { selected?.let { onReplace(exercise.id, it, future) }; onDismiss() }, onSecondary = onDismiss,
                        primaryEnabled = selected != null, modifier = Modifier.padding(top = 12.dp), primaryModifier = Modifier.testTag("apply_replacement"))
                }
            }
        }
        ExerciseAction.REMOVE -> if (exercise != null) ConfirmDialog(R.string.remove_session_exercise, R.string.remove_session_exercise_hint, R.string.remove,
            onConfirm = { onRemove(exercise.id); onDismiss() }, onDismiss = onDismiss)
        else -> Unit
    }
}
