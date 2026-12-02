package br.com.treino.ui.workout

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.*
import br.com.treino.ui.components.*
import br.com.treino.ui.theme.*
import kotlinx.coroutines.launch

@Composable
internal fun WorkoutSetRow(set: SetLog, exerciseName: String, state: WorkoutUiState,
    onFocus: (WorkoutFieldKey) -> Unit, onEdit: (WorkoutFieldKey, String) -> Unit,
    onComplete: () -> Unit, onRemove: () -> Unit, onDoneEditing: () -> Unit,
    onRequestFocus: (WorkoutFieldKey) -> Unit,
    active: Boolean = false,
    onStartTimer: (() -> Unit)? = null,
) {
    val warmupBadge = stringResource(R.string.warmup_badge)
    val number = seriesNumber(set, state.session)
    val completed = set.status == SetStatus.COMPLETED
    val focused = state.focused?.setId == set.id
    val required = if (set.prescriptionSnapshot.minDurationSeconds == null) WorkoutField.REPS else WorkoutField.DURATION
    val ready = (state.drafts[WorkoutFieldKey(set.id, required)] ?: setFieldText(set, required, state.settings.weightUnit)).toIntOrNull()?.let { it > 0 } == true && state.invalid.none { it.setId == set.id }
    val warmups = state.session?.exercises?.firstOrNull { e -> e.sets.any { it.id == set.id } }?.sets?.count { it.setType == SetType.WARMUP } ?: 1
    val enlarged = LocalDensity.current.fontScale > 1.6f
    val background = when {
        focused -> MaterialTheme.colorScheme.surfaceContainerHigh
        completed -> MaterialTheme.training.completedContainer
        active -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surface
    }
    val emphasizedAction = active && ready && !completed
    val status = stringResource(if (completed) R.string.set_completed_description else R.string.complete_set_description, number, exerciseName)
    val doneState = stringResource(if (completed) R.string.history_completed else R.string.ficha_pending)
    val uncomplete = stringResource(R.string.ficha_uncomplete, number, exerciseName)
    val remove = stringResource(R.string.remove_set_description, number, exerciseName)
    val badge: @Composable () -> Unit = {
        var menu by remember { mutableStateOf(false) }
        Box {
            Column(Modifier.width(if (enlarged) 56.dp else 40.dp).heightIn(min = 48.dp)
                .then(if (set.isAdded) Modifier.clickable { menu = true }.semantics { contentDescription = remove } else Modifier),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(if (set.setType == SetType.WARMUP) (if (warmups > 1) "$warmupBadge$number" else warmupBadge) else number.toString(), style = TreinoType.compactNumber)
                if (set.isAdded || set.setType == SetType.WARMUP) Text(stringResource(if (set.isAdded) R.string.extra_set else R.string.warmup_short), style = MaterialTheme.typography.labelSmall)
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.remove_set)) }, onClick = { menu = false; onRemove() })
            }
        }
    }
    val done: @Composable () -> Unit = {
        val fill = when {
            emphasizedAction -> MaterialTheme.colorScheme.primary
            completed -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surface
        }
        val border = if (ready) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
        val tint = when {
            emphasizedAction -> MaterialTheme.colorScheme.onPrimary
            completed -> MaterialTheme.training.completed
            ready -> MaterialTheme.colorScheme.onSurface
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
        Box(Modifier.width(56.dp).heightIn(min = 48.dp).background(fill, TreinoShape.action)
            .then(if (completed || emphasizedAction) Modifier else Modifier.border(1.dp, border, TreinoShape.action))
            .toggleable(completed, enabled = !state.finishing, role = Role.Checkbox, onValueChange = { onComplete() })
            .semantics { contentDescription = if (completed) uncomplete else status; stateDescription = doneState }
            .testTag("complete_${set.id}"), contentAlignment = Alignment.Center) {
            FichaIcon(R.drawable.ficha_check, null, tint = tint)
        }
    }
    val fields: @Composable RowScope.() -> Unit = {
        if (set.prescriptionSnapshot.minDurationSeconds == null) {
            WorkoutNumberField(set, WorkoutField.WEIGHT, exerciseName, state, onFocus, onRequestFocus, onEdit, onComplete, onDoneEditing, Modifier.weight(1.15f))
            WorkoutNumberField(set, WorkoutField.REPS, exerciseName, state, onFocus, onRequestFocus, onEdit, onComplete, onDoneEditing, Modifier.weight(1f))
        } else {
            val key = WorkoutFieldKey(set.id, WorkoutField.DURATION)
            val raw = state.drafts[key] ?: setFieldText(set, key.field, state.settings.weightUnit)
            val time = raw.toIntOrNull()?.let(::formatWorkoutDuration) ?: "–"
            val colors = MaterialTheme.colorScheme
            val editDescription = stringResource(R.string.duration_field_description, number, exerciseName)
            val showingGoal = set.durationSeconds == null && key !in state.drafts && raw.isNotBlank()
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .background(MaterialTheme.training.field, TreinoShape.field)
                    .border(1.dp, if (focused) MaterialTheme.training.focus else colors.outline, TreinoShape.field)
                    .clickable(enabled = !state.finishing, role = Role.Button) { onFocus(key) }
                    .semantics { contentDescription = editDescription }
                    .testTag("duration_${set.id}").padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showingGoal) Text(stringResource(R.string.duration_goal_label), style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant)
                Text(time, Modifier.weight(1f), style = TreinoType.number, textAlign = TextAlign.End,
                    color = if (showingGoal) colors.onSurfaceVariant else colors.onSurface)
                FichaIcon(R.drawable.ficha_edit_note, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            }
        }
    }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).semantics { isTraversalGroup = true }) {
      Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)
          .background(background, TreinoShape.action)
          .then(if (active) Modifier.border(1.dp, MaterialTheme.training.completed, TreinoShape.action) else Modifier)
          .testTag("set_highlight_${set.id}").padding(8.dp)) {
        if (enlarged) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { badge(); Spacer(Modifier.weight(1f)); done() }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = fields)
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            badge(); Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), content = fields); done()
        }
        if (onStartTimer != null) TextButton(
            onClick = onStartTimer,
            enabled = state.exerciseCountdown == null && !state.finishing,
            modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp).testTag("start_exercise_timer_${set.id}"),
        ) { Text(stringResource(R.string.exercise_timer_open)) }
      }
        val achievement = state.achievements[set.id]
        val message = when {
            achievement?.loadRecord == true -> stringResource(R.string.live_load_record, formatWorkoutNumber(displayWeight(set.weightKg ?: 0.0, state.settings.weightUnit)), weightUnitLabel(state.settings.weightUnit))
            achievement?.repsRecord == true -> stringResource(R.string.live_reps_record)
            achievement?.durationRecord == true && set.durationSeconds != null ->
                stringResource(R.string.live_duration_record, formatWorkoutDuration(set.durationSeconds))
            achievement?.weightDeltaKg != null -> stringResource(R.string.live_weight_delta,
                (if (achievement.weightDeltaKg > 0) "+" else "") + formatWorkoutNumber(displayWeight(achievement.weightDeltaKg, state.settings.weightUnit)), weightUnitLabel(state.settings.weightUnit))
            else -> ""
        }
        // Reserve the status line before completion so fields never move when a badge appears.
        Text(message.ifEmpty { " " }, Modifier.fillMaxWidth().padding(horizontal=16.dp).heightIn(min = 24.dp).testTag("achievement_${set.id}")
            .then(if(message.isEmpty()) Modifier.clearAndSetSemantics {} else Modifier.semantics { contentDescription=message }),
            maxLines=1, overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            style=MaterialTheme.typography.labelSmall, color=if(achievement?.loadRecord==true || achievement?.repsRecord==true || achievement?.durationRecord==true || (achievement?.weightDeltaKg ?: 0.0)>0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkoutNumberField(set: SetLog, field: WorkoutField, exerciseName: String, state: WorkoutUiState,
    onFocus: (WorkoutFieldKey) -> Unit, onRequestFocus: (WorkoutFieldKey) -> Unit, onEdit: (WorkoutFieldKey, String) -> Unit,
    onComplete: () -> Unit, onDoneEditing: () -> Unit, modifier: Modifier,
) {
    val warmupBadge=stringResource(R.string.warmup_badge)
    val invalidDescription=stringResource(R.string.invalid_set_values)
    val number = seriesNumber(set, state.session)
    val key = WorkoutFieldKey(set.id, field)
    val requester = remember(key) { FocusRequester() }
    val bring = remember(key) { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(state.focusRequest) { if (state.focusRequest == key) requester.requestFocus() }
    val focused = state.focused == key
    val completed = set.status == SetStatus.COMPLETED
    val raw = state.drafts[key] ?: setFieldText(set, field, state.settings.weightUnit)
    val edited = state.drafts.containsKey(key) || when(field) { WorkoutField.WEIGHT -> set.weightEdited; WorkoutField.REPS -> set.repsEdited; WorkoutField.DURATION -> set.durationEdited }
    val description = stringResource(when(field) { WorkoutField.WEIGHT -> R.string.weight_field_description; WorkoutField.REPS -> R.string.reps_field_description; WorkoutField.DURATION -> R.string.duration_field_description }, number, exerciseName)
    val origin = stringResource(if (edited || completed) R.string.ficha_manual else R.string.ficha_copied)
    val unit = when(field) { WorkoutField.WEIGHT -> weightUnitLabel(state.settings.weightUnit); WorkoutField.REPS -> stringResource(R.string.unit_repetitions); WorkoutField.DURATION -> stringResource(R.string.unit_seconds) }
    val invalid = key in state.invalid
    val border = when { invalid -> MaterialTheme.colorScheme.error; focused -> MaterialTheme.training.focus; completed -> androidx.compose.ui.graphics.Color.Transparent; else -> MaterialTheme.colorScheme.outline }
    val ink = if (edited || completed || focused) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    BasicTextField(raw, { onEdit(key, it) }, enabled = !state.finishing, singleLine = true,
        textStyle = TreinoType.number.copy(color = ink, textAlign = TextAlign.End), cursorBrush = SolidColor(MaterialTheme.training.focus),
        modifier = modifier.heightIn(min = 48.dp).focusRequester(requester).bringIntoViewRequester(bring)
            .onFocusChanged { if (it.isFocused) { onFocus(key); scope.launch { bring.bringIntoView() } } }
            .semantics { contentDescription = description; if (raw.isNotBlank()) stateDescription = origin; if (invalid) error(invalidDescription) }
            .testTag("${field.name.lowercase()}_${set.id}"),
        keyboardOptions = KeyboardOptions(keyboardType = if (field == WorkoutField.WEIGHT) KeyboardType.Decimal else KeyboardType.Number,
            imeAction = if (field == WorkoutField.WEIGHT) ImeAction.Next else ImeAction.Done),
        keyboardActions = KeyboardActions(onNext = { onRequestFocus(WorkoutFieldKey(set.id, WorkoutField.REPS)) },
            onDone = { if (completed) { if (state.invalid.none { it.setId == set.id }) onDoneEditing() } else onComplete() }),
        decorationBox = { input ->
            Row(Modifier.heightIn(min = 48.dp).background(if (completed && !focused) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.training.field, TreinoShape.field)
                .border(if (focused || invalid) 2.dp else 1.dp, border, TreinoShape.field).padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    if (raw.isBlank()) Text("–", style = TreinoType.number, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    input()
                }
                if (LocalDensity.current.fontScale < 1.3f) Text(unit, Modifier.width(30.dp), textAlign = TextAlign.End,
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        })
}
