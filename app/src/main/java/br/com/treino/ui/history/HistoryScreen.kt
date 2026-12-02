package br.com.treino.ui.history

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.*
import br.com.treino.ui.components.*
import br.com.treino.ui.theme.*
import br.com.treino.ui.workout.weightUnitLabel
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(sessions: List<WorkoutSession>, unit: WeightUnit, onOpen: (UUID) -> Unit, onProgress: (() -> Unit)? = null) {
    var query by rememberSaveable { mutableStateOf("") }
    val finished = remember(sessions, query) { finishedWorkouts(sessions, query) }
    val zone = ZoneId.systemDefault()
    val locale = Locale.getDefault()
    val groups = finished.groupBy { YearMonth.from(it.startedAt.atZone(zone)) }
    Column(Modifier.fillMaxSize()) {
        if(onProgress!=null) TreinoOutlinedButton(onClick=onProgress,modifier=Modifier.fillMaxWidth().padding(16.dp).testTag("open_progress")) { Text(stringResource(R.string.progress_open)) }
        OutlinedTextField(query, { query = it }, singleLine = true, shape = TreinoShape.field,
            label = { Text(stringResource(R.string.history_search)) },
            leadingIcon = { FichaIcon(R.drawable.ficha_search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { FichaIcon(R.drawable.ficha_close, stringResource(R.string.ficha_clear_search)) } },
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedContainerColor = MaterialTheme.training.field, focusedContainerColor = MaterialTheme.training.field),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("history_search"))
        Text(pluralStringResource(R.plurals.workout_count, finished.size, finished.size), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.weight(1f).testTag("history_list"), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (finished.isEmpty()) item { EmptyContent(stringResource(if (query.isBlank()) R.string.no_history else R.string.history_search_empty)) }
            groups.forEach { (month, workouts) ->
                stickyHeader {
                    Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale)).uppercase(locale),
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(horizontal = 16.dp, vertical = 12.dp).semantics { heading() },
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(workouts, key = { it.id }) { session ->
                    val date = historyDate(session.startedAt)
                    val description = stringResource(R.string.history_open_workout, session.workoutNameSnapshot, date)
                    val summary = summarizeWorkout(session, session.finishedAt!!)
                    val total = session.exercises.sumOf { e -> e.sets.count { it.setType == SetType.WORKING } }
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).clickable { onOpen(session.id) }.semantics { contentDescription = description }
                        .padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 56.dp).testTag("history_${session.id}"),
                        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.widthIn(min = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(DateTimeFormatter.ofPattern("dd", locale).withZone(zone).format(session.startedAt), style = TreinoType.number)
                            Text(DateTimeFormatter.ofPattern("EEE", locale).withZone(zone).format(session.startedAt).uppercase(locale), style = MaterialTheme.typography.labelSmall)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(session.workoutNameSnapshot, style = MaterialTheme.typography.titleSmall)
                            Text(pluralStringResource(R.plurals.ficha_history_summary, total, summary.elapsedSeconds / 60, summary.completedSets, total,
                                formatGroupedWorkoutNumber(displayWeight(summary.volumeKg, unit)), weightUnitLabel(unit)), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}
