package br.com.treino.ui.workout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.WorkoutSummary
import br.com.treino.domain.usecase.displayWeight
import br.com.treino.domain.usecase.formatGroupedWorkoutNumber
import br.com.treino.ui.components.*
import br.com.treino.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FinishWorkoutSheet(
    session: WorkoutSession,
    summary: WorkoutSummary,
    workingTotal: Int,
    state: WorkoutUiState,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onNotes: (String) -> Unit,
    onReview: (SetLog) -> Unit,
    onDiscard: () -> Unit,
) {
    var notes by rememberSaveable(session.id.toString()) { mutableStateOf(session.notes) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val canCommit = !state.finishing && state.pendingWrites == 0
    val pending = remember(session.exercises) {
        session.exercises.mapNotNull { exercise ->
            val sets = exercise.sets.filter { it.status == SetStatus.PENDING || it.status == SetStatus.ACTIVE }
            sets.takeIf { it.isNotEmpty() }?.let { exercise to it }
        }
    }
    val progressLabel = pluralStringResource(R.plurals.ficha_working_progress, workingTotal, summary.completedSets, workingTotal)
    val colors = MaterialTheme.colorScheme

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.background,
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                Text(stringResource(R.string.finish_workout), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                Text(session.workoutNameSnapshot, Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FinishSummary(summary, workingTotal, progressLabel, state.settings.weightUnit)
                if (pending.isNotEmpty()) PendingSetsCard(pending, onReview)
                EditorField(notes, { notes = it; onNotes(it) }, stringResource(R.string.workout_notes), singleLine = false)
                TextButton(
                    onClick = { confirmDiscard = true },
                    enabled = canCommit,
                    modifier = Modifier.heightIn(min = TreinoSpace.touch).testTag("discard_workout"),
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                ) {
                    FichaIcon(R.drawable.ficha_delete_forever, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.ficha_discard))
                }
                ErrorText(state.error)
            }
            Surface(color = colors.background) {
                Column {
                    HorizontalDivider(color = colors.outlineVariant)
                    TreinoActionButtons(
                        primaryText = stringResource(if (state.finishing) R.string.saving_workout else R.string.save_workout),
                        secondaryText = stringResource(R.string.return_to_workout),
                        onPrimary = onSave,
                        onSecondary = onDismiss,
                        primaryEnabled = canCommit,
                        secondaryEnabled = !state.finishing,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).testTag("finish_actions"),
                    )
                }
            }
        }
    }

    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        shape = TreinoShape.panel,
        containerColor = colors.surface,
        icon = { FichaIcon(R.drawable.ficha_delete_forever, null, tint = colors.error) },
        title = { Text(stringResource(R.string.ficha_discard_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column {
                    Text(session.workoutNameSnapshot, style = MaterialTheme.typography.titleSmall)
                    Text(progressLabel, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                Text(stringResource(R.string.ficha_discard_hint))
            }
        },
        confirmButton = {
            Button(
                onClick = { confirmDiscard = false; onDiscard() },
                enabled = canCommit,
                shape = TreinoShape.action,
                modifier = Modifier.heightIn(min = TreinoSpace.touch),
                colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
            ) { Text(stringResource(R.string.ficha_discard_action)) }
        },
        dismissButton = {
            TextButton(
                onClick = { confirmDiscard = false },
                modifier = Modifier.heightIn(min = TreinoSpace.touch).testTag("cancel_discard_workout"),
            ) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FinishSummary(summary: WorkoutSummary, total: Int, progressLabel: String, unit: WeightUnit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = TreinoShape.panel, color = colors.surfaceVariant) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.duration), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Text(stringResource(R.string.workout_minutes, summary.elapsedSeconds / 60), style = TreinoType.compactNumber)
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.progress_volume), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    val volume = formatGroupedWorkoutNumber(displayWeight(summary.volumeKg, unit))
                    Text("$volume ${weightUnitLabel(unit)}", style = TreinoType.compactNumber)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(progressLabel, style = MaterialTheme.typography.titleSmall)
                Text(pluralStringResource(R.plurals.exercise_count, summary.exercises, summary.exercises),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            val progress = (summary.completedSets.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(4.dp).clearAndSetSemantics {},
                trackColor = colors.outlineVariant,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PendingSetsCard(pending: List<Pair<ExerciseSession, List<SetLog>>>, onReview: (SetLog) -> Unit) {
    var details by rememberSaveable { mutableStateOf(false) }
    val count = pending.sumOf { (_, sets) -> sets.size }
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth(),
        shape = TreinoShape.action,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                FichaIcon(R.drawable.ficha_warning, null, Modifier.size(20.dp), tint = MaterialTheme.training.attention)
                Column(Modifier.weight(1f)) {
                    Text(pluralStringResource(R.plurals.ficha_unfinished_message, count, count), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.finish_pending_explanation), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = { onReview(pending.first().second.first()) },
                    modifier = Modifier.heightIn(min = TreinoSpace.touch),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text(stringResource(R.string.ficha_review_pending)) }
                TextButton(
                    onClick = { details = !details },
                    modifier = Modifier.heightIn(min = TreinoSpace.touch).testTag("finish_pending_toggle"),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant),
                ) {
                    Text(stringResource(if (details) R.string.finish_hide_pending else R.string.finish_show_pending))
                    FichaIcon(R.drawable.ficha_expand_more, null, Modifier.size(18.dp).rotate(if (details) 180f else 0f))
                }
            }
            if (details) Column(Modifier.testTag("finish_pending_details")) {
                pending.forEach { (exercise, sets) ->
                    HorizontalDivider(color = colors.outlineVariant)
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(exercise.exerciseNameSnapshot, style = MaterialTheme.typography.titleSmall)
                        val pendingIds = sets.map { it.id }.toSet()
                        exercise.sets.groupBy { it.setType }.forEach { (type, group) ->
                            val numbers = group.mapIndexedNotNull { index, set -> (index + 1).takeIf { set.id in pendingIds } }
                            if (numbers.isNotEmpty()) {
                                val label = if (type == SetType.WARMUP) R.plurals.finish_pending_warmup else R.plurals.finish_pending_working
                                Text(pluralStringResource(label, numbers.size, numbers.joinToString()),
                                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
