package br.com.treino.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.domain.repository.*
import br.com.treino.domain.usecase.*
import br.com.treino.ui.components.*
import br.com.treino.ui.theme.*
import br.com.treino.ui.workout.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

@Composable
fun HomeScreen(programs: ProgramRepository, sessions: SessionRepository, onSession: (UUID) -> Unit, onPrograms: () -> Unit,
    onEdit: (UUID) -> Unit, onHistory: (UUID) -> Unit = {}, exercises: ExerciseRepository? = null,
    selectedProgramId: UUID? = null, onProgramSelected: (UUID) -> Unit = {}, onImport: (Boolean) -> Unit = { onPrograms() }, unit: WeightUnit = WeightUnit.KG, onAllHistory: (() -> Unit)? = null, onCreateProgram: (() -> Unit)? = null) {
    val vm: HomeViewModel = viewModel(factory = simpleViewModelFactory { HomeViewModel(programs, sessions, exercises) })
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.openSessionId) { state.openSessionId?.let { vm.opened(); onSession(it) } }
    LaunchedEffect(selectedProgramId) { selectedProgramId?.let(vm::select) }
    LaunchedEffect(state.programs, selectedProgramId) {
        if (!state.loading && selectedProgramId != null && state.programs.none { it.id == selectedProgramId }) state.selected?.id?.let(onProgramSelected)
    }
    HomeContent(state, { vm.select(it); onProgramSelected(it) }, vm::start, vm::resume, onPrograms, onEdit, onHistory, onImport, unit, onAllHistory, onCreateProgram)
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun HomeContent(state: HomeUiState, onSelect: (UUID) -> Unit, onStart: (UUID) -> Unit, onResume: (UUID) -> Unit,
    onPrograms: () -> Unit, onEdit: (UUID) -> Unit, onHistory: (UUID) -> Unit = {}, onImport: (Boolean) -> Unit = { onPrograms() }, unit: WeightUnit = WeightUnit.KG, onAllHistory: (() -> Unit)? = null, onCreateProgram: (() -> Unit)? = null) {
    if (state.loading) { LinearProgressIndicator(Modifier.fillMaxWidth()); return }
    var chooseProgram by remember { mutableStateOf(false) }
    val locale = Locale.forLanguageTag("pt-BR")
    val zone = ZoneId.systemDefault()
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        if (state.programs.isEmpty()) item {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                EmptyContent(stringResource(R.string.no_programs))
                TreinoButton(onClick = onCreateProgram ?: onPrograms, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.new_program)) }
                TreinoOutlinedButton(onClick = { onImport(false) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.import_program)) }
                TextButton(onClick = { onImport(true) }) { Text(stringResource(R.string.example_abc)) }
            }
        }
        state.selected?.let { program ->
            item {
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FichaIcon(R.drawable.ficha_list_alt, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(Modifier.weight(1f)) { Text(stringResource(R.string.ficha_program), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(program.name, style = MaterialTheme.typography.bodyLarge) }
                    TextButton(onClick = { chooseProgram = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.ficha_change)); FichaIcon(R.drawable.ficha_expand_more, null)
                    }
                }
                Spacer(Modifier.fillMaxWidth().height(8.dp))
            }
            val next = state.next
            state.active?.let { active -> item {
                val summary = summarizeWorkout(active, state.now)
                val total = active.exercises.sumOf { e -> e.sets.count { it.setType == SetType.WORKING } }
                Surface(color = MaterialTheme.colorScheme.primaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.active_workout), color = MaterialTheme.training.completed, style = MaterialTheme.typography.labelMedium)
                        Text(active.workoutNameSnapshot, style = MaterialTheme.typography.headlineLarge)
                        Text(formatWorkoutTime(summary.elapsedSeconds), style = TreinoType.timer)
                        Text(pluralStringResource(R.plurals.ficha_working_progress, total, summary.completedSets, total), style = MaterialTheme.typography.bodyMedium)
                        TreinoButton(onClick = { onResume(active.id) }, modifier = Modifier.fillMaxWidth().testTag("resume_workout")) {
                            FichaIcon(R.drawable.ficha_play_arrow, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.resume_workout))
                        }
                    }
                }
                Spacer(Modifier.fillMaxWidth().height(8.dp))
            } }
            if (next != null) item(key = "next-${next.id}") {
                var showExercises by rememberSaveable { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.next_workout).uppercase(locale), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(next.name, style = MaterialTheme.typography.headlineLarge)
                    Text(stringResource(R.string.ficha_exercise_count_sets, pluralStringResource(R.plurals.exercise_count, next.exercises.size, next.exercises.size),
                        next.exercises.sumOf { e -> e.sets.count { it.setType == SetType.WORKING } }.let { pluralStringResource(R.plurals.set_count, it, it) }), style = MaterialTheme.typography.bodyMedium)
                    val latest = state.sessions.filter { it.workoutTemplateId == next.id && it.finishedAt != null }.maxByOrNull { it.finishedAt!! }
                    Text(stringResource(R.string.last_workout, latest?.finishedAt?.let { DateTimeFormatter.ofPattern("EEE, dd MMM", locale).withZone(zone).format(it) } ?: stringResource(R.string.never_trained)),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val ready = next.exercises.isNotEmpty() && next.exercises.all { it.sets.isNotEmpty() }
                    if (state.active == null) {
                        TreinoButton(onClick = { onStart(next.id) }, enabled = ready && !state.busy, modifier = Modifier.fillMaxWidth().testTag("start_workout")) {
                            FichaIcon(R.drawable.ficha_play_arrow, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.ficha_start_named, next.name))
                        }
                        if (!ready) TextButton(onClick = { onEdit(program.id) }) { Text(stringResource(R.string.complete_workout_template)) }
                    } else Text(stringResource(R.string.ficha_next_blocked), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val names = next.exercises.mapNotNull { state.exerciseNames[it.exerciseId] }
                    if (names.isNotEmpty()) {
                        TextButton(
                            onClick = { showExercises = !showExercises },
                            modifier = Modifier.heightIn(min = TreinoSpace.touch).testTag("home_exercise_toggle"),
                        ) {
                            Text(stringResource(if (showExercises) R.string.home_hide_exercises else R.string.home_show_exercises))
                            Spacer(Modifier.width(4.dp))
                            FichaIcon(R.drawable.ficha_expand_more, null, Modifier.rotate(if (showExercises) 180f else 0f))
                        }
                        if (showExercises) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            names.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                    if (program.workouts.any { it.id != next.id }) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.ficha_other_workout), Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.bodyMedium)
                        program.workouts.filter { it.id != next.id }.forEach { w -> TreinoOutlinedButton(onClick = { onStart(w.id) },
                            enabled = state.active == null && !state.busy && w.exercises.isNotEmpty() && w.exercises.all { it.sets.isNotEmpty() }) { Text(w.name) } }
                    }
                    if (program.workouts.isEmpty()) TextButton(onClick = { onEdit(program.id) }) { Text(stringResource(R.string.add_workout)) }
                    ErrorText(state.error)
                }
            }
        }
        item {
            Spacer(Modifier.fillMaxWidth().height(8.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.recent_workouts).uppercase(locale), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.labelMedium)
                if (onAllHistory != null) TextButton(onClick = onAllHistory) { Text(stringResource(R.string.ficha_view_history)) }
            }
        }
        val recent = state.sessions.filter { it.finishedAt != null }.sortedByDescending { it.finishedAt }.take(3)
        if (recent.isEmpty()) item { Text(stringResource(R.string.no_history), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        recent.forEach { session -> item(key = session.id) {
            val summary = summarizeWorkout(session, session.finishedAt!!)
            val date = DateTimeFormatter.ofPattern("dd MMM HH:mm", locale).withZone(zone).format(session.startedAt)
            val description = stringResource(R.string.history_open_workout, session.workoutNameSnapshot, date)
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).heightIn(min = 72.dp).clickable { onHistory(session.id) }
                .semantics { contentDescription = description }.testTag("recent_${session.id}").padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(DateTimeFormatter.ofPattern("dd", locale).withZone(zone).format(session.startedAt), style = TreinoType.number)
                    Text(DateTimeFormatter.ofPattern("EEE", locale).withZone(zone).format(session.startedAt).uppercase(locale), style = MaterialTheme.typography.labelSmall)
                }
                Column(Modifier.weight(1f)) {
                    Text(session.workoutNameSnapshot, style = MaterialTheme.typography.titleSmall)
                    Text(pluralStringResource(R.plurals.ficha_recent_summary, summary.completedSets, summary.elapsedSeconds / 60, summary.completedSets,
                        formatGroupedWorkoutNumber(displayWeight(summary.volumeKg, unit)), weightUnitLabel(unit)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        } }
    }
    if (chooseProgram) ModalBottomSheet(onDismissRequest = { chooseProgram = false }) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(stringResource(R.string.design_current_program), style = MaterialTheme.typography.titleLarge)
            state.programs.forEach { p -> Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onSelect(p.id); chooseProgram = false }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(state.selected?.id == p.id, { onSelect(p.id); chooseProgram = false }); Text(p.name, Modifier.weight(1f))
            } }
            Spacer(Modifier.height(24.dp))
        }
    }
}
