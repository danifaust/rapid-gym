package br.com.treino.ui.workout

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.*
import br.com.treino.ui.components.*
import br.com.treino.ui.theme.*
import kotlinx.coroutines.*

@Composable
internal fun WorkoutAdjustmentBar(key: WorkoutFieldKey, set: SetLog, exerciseName: String, state: WorkoutUiState,
    onAdjust: (Double) -> Unit, onEditDuration: (String) -> Unit, onComplete: () -> Unit, onClose: () -> Unit,
    stepKey: String, onStep: (Double) -> Unit,
) {
    val unit = when (key.field) { WorkoutField.WEIGHT -> weightUnitLabel(state.settings.weightUnit); WorkoutField.REPS -> stringResource(R.string.unit_repetitions); WorkoutField.DURATION -> stringResource(R.string.unit_seconds) }
    val steps = when(key.field) {
        WorkoutField.WEIGHT -> if (state.settings.weightUnit == WeightUnit.KG) listOf(1.0, 2.5, 5.0) else listOf(2.5, 5.0, 10.0)
        WorkoutField.REPS -> listOf(1.0)
        WorkoutField.DURATION -> listOf(5.0, 15.0, 30.0)
    }
    val step = state.adjustmentSteps[stepKey]?.takeIf { it in steps } ?: steps.first()
    var menu by remember { mutableStateOf(false) }
    val completed = set.status == SetStatus.COMPLETED
    val editingDuration = key.field == WorkoutField.DURATION
    val title = stringResource(if (completed) R.string.ficha_correct_series else when(key.field) {
        WorkoutField.WEIGHT -> R.string.adjust_weight_title; WorkoutField.REPS -> R.string.adjust_reps_title; WorkoutField.DURATION -> R.string.adjust_duration_title
    }, seriesNumber(set, state.session))
    val raw = state.drafts[key] ?: setFieldText(set, key.field, state.settings.weightUnit)
    val value = stringResource(R.string.value_with_unit, raw.ifBlank { stringResource(R.string.empty_value) }, unit)
    val invalid = state.invalid.any { it.setId == set.id }
    val requiredField = if (set.prescriptionSnapshot.minDurationSeconds != null) WorkoutField.DURATION else WorkoutField.REPS
    val requiredRaw = state.drafts[WorkoutFieldKey(set.id, requiredField)] ?: setFieldText(set, requiredField, state.settings.weightUnit)
    val positive = (requiredRaw.toIntOrNull() ?: 0) > 0
    val contextError = if (invalid) stringResource(R.string.invalid_set_values) else if (!positive) stringResource(R.string.ficha_enter_result) else null
    val compact = LocalDensity.current.fontScale > 1.6f
    val rest = state.session?.takeIf { state.settings.restTimerEnabled }?.restEndsAt?.let { formatWorkoutTime(remainingRestSeconds(it, state.now)) }
        ?: state.session?.takeIf { state.settings.restTimerEnabled }?.restExpiredAt?.let { "+" + formatWorkoutTime(java.time.Duration.between(it, state.now).seconds.coerceAtLeast(0)) }
    val stepSelector: @Composable () -> Unit = {
        if (steps.size > 1) Box {
                OutlinedButton(onClick = { menu = true }, enabled = !state.finishing, shape = TreinoShape.action,
                    contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.heightIn(min = 56.dp).widthIn(min = 56.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.ficha_step, formatWorkoutNumber(step), unit), style = MaterialTheme.typography.labelSmall)
                        FichaIcon(R.drawable.ficha_expand_more, null, Modifier.size(16.dp))
                    }
                }
                DropdownMenu(menu, { menu = false }) { steps.forEach { amount ->
                    DropdownMenuItem(text = { Text(stringResource(R.string.ficha_step_value, formatWorkoutNumber(amount), unit)) },
                        onClick = { onStep(amount); menu = false })
                } }
            }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("workout_adjustment_bar")) {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite; contentDescription = "$title · $exerciseName" })
                if (!compact) Text(contextError ?: exerciseName, style = MaterialTheme.typography.bodySmall,
                    color = if (invalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (rest != null && !compact) Text(rest, style = TreinoType.compactNumber, color = MaterialTheme.training.rest, maxLines = 1)
            IconButton(onClick = onClose) { FichaIcon(R.drawable.ficha_keyboard_hide, stringResource(R.string.close_adjustment)) }
        }
        if (compact) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(contextError ?: rest.orEmpty(), Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium, color = if (invalid) MaterialTheme.colorScheme.error else MaterialTheme.training.rest)
            stepSelector()
        }
        if (editingDuration) key(set.id) {
            DurationFields(raw, onEditDuration, stringResource(R.string.duration_actual_label), "workout_duration",
                onDone = { if (!completed) onComplete() else if (!invalid) onClose() })
            Spacer(Modifier.height(8.dp))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val fieldName = stringResource(when(key.field) { WorkoutField.WEIGHT -> R.string.ficha_weight; WorkoutField.REPS -> R.string.repetitions; WorkoutField.DURATION -> R.string.duration })
            RepeatAdjustment(-step, unit, fieldName, !state.finishing && key !in state.invalid, compact, if (compact) Modifier.width(64.dp) else Modifier.weight(1f), onAdjust)
            if (!editingDuration) Text(value, Modifier.weight(if (compact) 1.4f else 1.7f), style = if (compact) TreinoType.number else TreinoType.timer,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            RepeatAdjustment(step, unit, fieldName, !state.finishing && key !in state.invalid, compact, if (compact) Modifier.width(64.dp) else Modifier.weight(1f), onAdjust)
            if (!compact) stepSelector()
        }
        TreinoButton(onClick = if (completed) onClose else onComplete, enabled = !state.finishing && !invalid && positive,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("editor_complete_set")) {
            FichaIcon(R.drawable.ficha_check, null); Spacer(Modifier.width(8.dp))
            Text(stringResource(if (completed) R.string.ficha_save_correction else R.string.complete_current_set, seriesNumber(set, state.session)))
        }
    }
}

@Composable
private fun RepeatAdjustment(delta: Double, unit: String, fieldName: String, enabled: Boolean, compact: Boolean,
    modifier: Modifier, onAdjust: (Double) -> Unit) {
    val view = LocalView.current
    val callback by rememberUpdatedState(onAdjust)
    val number = (if (delta > 0) "+" else "") + formatWorkoutNumber(delta)
    val description = stringResource(R.string.ficha_adjust_description, fieldName.lowercase(), number, unit)
    val act = { callback(delta); view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); Unit }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = TreinoShape.field,
        modifier = modifier.heightIn(min = 56.dp).semantics {
            role = Role.Button; contentDescription = description
            if (enabled) onClick { act(); true } else disabled()
        }.pointerInput(enabled, delta) {
            if (enabled) detectTapGestures(onPress = {
                act()
                coroutineScope {
                    val repeating = launch { delay(400); while (isActive) { act(); delay(120) } }
                    try { tryAwaitRelease() } finally { repeating.cancel() }
                }
            })
        }) {
        Column(Modifier.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            FichaIcon(if (delta < 0) R.drawable.ficha_remove else R.drawable.ficha_add, null)
            Text(if (compact) number else stringResource(if (delta < 0) R.string.decrease_value else R.string.increase_value),
                style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}
