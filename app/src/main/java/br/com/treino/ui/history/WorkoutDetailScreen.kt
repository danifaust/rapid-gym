package br.com.treino.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.ui.components.*
import java.util.UUID

@Composable
fun WorkoutDetailScreen(session: WorkoutSession?, unit: WeightUnit, loading: Boolean = false,
    onBack: () -> Unit, onExercise: (UUID) -> Unit) {
    EditorFrame(stringResource(R.string.history_details), onBack) { padding ->
        if (loading) return@EditorFrame
        if (session?.finishedAt == null) {
            Box(Modifier.padding(padding)) { EmptyContent(stringResource(R.string.history_not_found)) }
            return@EditorFrame
        }
        LazyColumn(Modifier.padding(padding).fillMaxSize().testTag("workout_history_detail"), contentPadding = PaddingValues(16.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(session.workoutNameSnapshot, style = MaterialTheme.typography.headlineSmall)
                    Text(historyDate(session.startedAt))
                    SavedWorkoutSummary(session, unit)
                    if (session.notes.isNotBlank()) Text(stringResource(R.string.history_notes, session.notes))
                    Text(stringResource(R.string.history_saved_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            session.exercises.sortedBy { it.orderIndex }.forEach { exercise ->
                item(key = "exercise-${exercise.id}") {
                    val description = stringResource(R.string.history_exercise_action, exercise.exerciseNameSnapshot)
                    Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp)) {
                        Row(modifier = if (exercise.exerciseId == null) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clickable { onExercise(exercise.exerciseId) }.semantics { contentDescription = description },
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(exercise.exerciseNameSnapshot, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                            if (exercise.exerciseId != null) FichaIcon(R.drawable.ficha_history, null, Modifier.padding(start = 8.dp))
                        }
                        if (exercise.equipmentSnapshot.isNotBlank()) Text(stringResource(R.string.history_equipment, exercise.equipmentSnapshot), style = MaterialTheme.typography.bodySmall)
                        Text(stringResource(R.string.history_rest, exercise.restSecondsSnapshot), style = MaterialTheme.typography.bodySmall)
                        if (exercise.notes.isNotBlank()) Text(stringResource(R.string.history_notes, exercise.notes))
                    }
                }
                items(exercise.sets.sortedBy { it.orderIndex }, key = { it.id }) { set -> SavedSetResult(set, unit); HorizontalDivider() }
            }
        }
    }
}
