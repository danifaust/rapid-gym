package br.com.treino.ui.programs

import br.com.treino.ui.components.TreinoButton as Button
import br.com.treino.ui.components.TreinoOutlinedButton as OutlinedButton

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import br.com.treino.R
import br.com.treino.domain.model.SetType
import br.com.treino.domain.usecase.*
import br.com.treino.ui.components.*
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExercisePrescriptionSheet(form: ExerciseTemplateForm, error: Int?, onChange: (ExerciseTemplateForm) -> Unit, onSave: () -> Unit, onDismiss: () -> Unit) {
    val initial = remember(form.id) { form }
    var discard by remember { mutableStateOf(false) }
    val close = { if (form != initial) discard = true else onDismiss() }
    ModalBottomSheet(onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.9f).imePadding().padding(16.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.edit_prescription), style = MaterialTheme.typography.titleLarge)
            EditorField(form.rest, { onChange(form.copy(rest = it)) }, stringResource(R.string.rest_seconds), numeric = true)
            EditorField(form.notes, { onChange(form.copy(notes = it)) }, stringResource(R.string.notes), singleLine = false)
            form.sets.forEachIndexed { index, set ->
                fun update(value: SetForm) = onChange(form.copy(sets = form.sets.mapIndexed { i, old -> if (i == index) value else old }))
                HorizontalDivider()
                Text(stringResource(R.string.set_number, index + 1), style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = set.type == SetType.WORKING, onClick = { update(set.copy(type = SetType.WORKING)) }, label = { Text(stringResource(R.string.working_set)) })
                    FilterChip(selected = set.type == SetType.WARMUP, onClick = { update(set.copy(type = SetType.WARMUP)) }, label = { Text(stringResource(R.string.warmup_set)) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !set.duration, onClick = { if (set.duration) update(set.copy(duration = false, minimum = "6", maximum = "10", target = "")) }, label = { Text(stringResource(R.string.repetitions)) })
                    FilterChip(selected = set.duration, onClick = { if (!set.duration) update(set.copy(duration = true, minimum = "480", maximum = "720", target = "")) }, label = { Text(stringResource(R.string.duration)) })
                }
                if (set.duration) key(set.id) {
                    DurationFields(set.minimum, { update(set.copy(minimum = it)) }, stringResource(R.string.duration_minimum), "prescription_min_duration")
                    DurationFields(set.maximum, { update(set.copy(maximum = it)) }, stringResource(R.string.duration_maximum), "prescription_max_duration")
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EditorField(set.minimum, { update(set.copy(minimum = it)) }, stringResource(R.string.min_reps), Modifier.weight(1f), numeric = true)
                        EditorField(set.maximum, { update(set.copy(maximum = it)) }, stringResource(R.string.max_reps), Modifier.weight(1f), numeric = true)
                    }
                    EditorField(set.target, { update(set.copy(target = it)) }, stringResource(R.string.target_reps_optional), numeric = true)
                    Text(stringResource(R.string.target_reps_hint), style = MaterialTheme.typography.bodySmall)
                }
                if (form.sets.size > 1) TextButton(onClick = { onChange(form.copy(sets = form.sets.filterIndexed { i, _ -> i != index })) }) { Text(stringResource(R.string.remove_set)) }
            }
            OutlinedButton(onClick = { onChange(form.copy(sets = form.sets + (form.sets.lastOrNull()?.copy(id = UUID.randomUUID()) ?: SetForm()))) }, enabled = form.sets.size < 100) { Text(stringResource(R.string.add_set)) }
            ErrorText(error)
            }
            TreinoActionButtons(primaryText = stringResource(R.string.apply_prescription), secondaryText = stringResource(R.string.cancel),
                onPrimary = onSave, onSecondary = close, modifier = Modifier.padding(top = 12.dp).testTag("prescription_actions"))
        }
    }
    if (discard) ConfirmDialog(R.string.discard_title, R.string.discard_message, R.string.discard,
        onConfirm = { discard = false; onDismiss() }, onDismiss = { discard = false })

}
