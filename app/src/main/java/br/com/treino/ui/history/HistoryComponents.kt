package br.com.treino.ui.history

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.*
import br.com.treino.ui.workout.formatWorkoutTime
import br.com.treino.ui.workout.weightUnitLabel
import br.com.treino.ui.theme.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

internal fun historyDate(instant: Instant): String = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
    .withLocale(Locale.getDefault()).withZone(ZoneId.systemDefault()).format(instant)

@Composable
internal fun SavedWorkoutSummary(session: WorkoutSession, unit: WeightUnit) {
    val summary = summarizeWorkout(session, session.finishedAt ?: session.startedAt)
    Text(stringResource(R.string.history_duration_total, formatWorkoutTime(summary.elapsedSeconds)),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(stringResource(R.string.history_summary_counts,
        pluralStringResource(R.plurals.exercise_count, summary.exercises, summary.exercises),
        pluralStringResource(R.plurals.history_completed_sets, summary.completedSets, summary.completedSets)), style = MaterialTheme.typography.bodyMedium)
    Text(stringResource(R.string.workout_volume, formatGroupedWorkoutNumber(displayWeight(summary.volumeKg, unit)), weightUnitLabel(unit)),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
internal fun SavedSetResult(set: SetLog, unit: WeightUnit) {
    val result = when {
        set.durationSeconds != null -> stringResource(R.string.history_duration, formatWorkoutTime(set.durationSeconds.toLong()))
        set.weightKg != null && set.reps != null -> stringResource(R.string.history_weight_reps,
            formatWorkoutNumber(displayWeight(set.weightKg, unit)), weightUnitLabel(unit), set.reps)
        set.reps != null -> stringResource(R.string.history_reps, set.reps)
        set.weightKg != null -> stringResource(R.string.history_weight_only,
            formatWorkoutNumber(displayWeight(set.weightKg, unit)), weightUnitLabel(unit))
        else -> stringResource(R.string.history_no_result)
    }
    val completed = set.status == SetStatus.COMPLETED
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.history_set_number, set.orderIndex + 1), modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge)
            Surface(color = if (completed) MaterialTheme.training.completedContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = TreinoShape.field) { Text(stringResource(when (set.status) {
                SetStatus.COMPLETED -> R.string.history_completed
                SetStatus.SKIPPED -> R.string.history_skipped
                else -> R.string.history_pending
            }), modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium,
                color = if (completed) MaterialTheme.training.completed else MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Text(if (completed || result == stringResource(R.string.history_no_result)) result
            else stringResource(R.string.history_skipped_value, result), style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (completed) FontWeight.Medium else FontWeight.Normal)
        if (set.setType == SetType.WARMUP) Text(stringResource(R.string.history_warmup), style = MaterialTheme.typography.bodySmall)
        if (set.isAdded) Text(stringResource(R.string.history_added_set), style = MaterialTheme.typography.bodySmall)
        if (completed && set.completedAt != null) {
            val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault())
                .withZone(ZoneId.systemDefault()).format(set.completedAt)
            Text(stringResource(R.string.history_completed_at, time), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
