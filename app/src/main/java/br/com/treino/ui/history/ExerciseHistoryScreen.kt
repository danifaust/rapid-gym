package br.com.treino.ui.history

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.exerciseHistory
import br.com.treino.ui.components.*
import java.util.UUID

@Composable
fun ExerciseHistoryScreen(exerciseId: UUID, sessions: List<WorkoutSession>, unit: WeightUnit,
    loading: Boolean = false, onBack: () -> Unit, onWorkout: (UUID) -> Unit, onProgress: (() -> Unit)? = null) {
    val history = remember(exerciseId, sessions) { exerciseHistory(sessions, exerciseId) }
    EditorFrame(stringResource(R.string.history_exercise_title), onBack) { padding ->
        if (loading) return@EditorFrame
        LazyColumn(Modifier.padding(padding).fillMaxSize().testTag("exercise_history_list"), contentPadding = PaddingValues(16.dp)) {
            if(onProgress!=null) item { TreinoOutlinedButton(onClick=onProgress,modifier=Modifier.fillMaxWidth().testTag("exercise_progress")) { Text(stringResource(R.string.progress_open)) } }
            if (history.isEmpty()) item { EmptyContent(stringResource(R.string.history_exercise_empty)) }
            history.forEach { entry ->
                item(key = "header-${entry.exercise.id}") {
                    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(entry.exercise.exerciseNameSnapshot, style = MaterialTheme.typography.titleLarge)
                        Text(historyDate(entry.workout.startedAt), style = MaterialTheme.typography.titleSmall)
                        Text(entry.workout.workoutNameSnapshot)
                        if (entry.exercise.equipmentSnapshot.isNotBlank()) Text(stringResource(R.string.history_equipment, entry.exercise.equipmentSnapshot), style = MaterialTheme.typography.bodySmall)
                        if (entry.exercise.notes.isNotBlank()) Text(stringResource(R.string.history_notes, entry.exercise.notes))
                    }
                }
                entry.exercise.sets.sortedBy { it.orderIndex }.forEach { set ->
                    item(key = set.id) { SavedSetResult(set, unit) }
                }
                item(key = "open-${entry.exercise.id}") {
                    TextButton(onClick = { onWorkout(entry.workout.id) }, modifier = Modifier.testTag("open_history_${entry.exercise.id}")) {
                        Text(stringResource(R.string.history_open_full_workout))
                    }
                    HorizontalDivider(Modifier.padding(bottom = 12.dp))
                }
            }
        }
    }
}
