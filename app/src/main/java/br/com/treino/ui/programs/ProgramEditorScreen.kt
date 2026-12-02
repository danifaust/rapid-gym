package br.com.treino.ui.programs

import br.com.treino.ui.components.TreinoButton as Button
import br.com.treino.ui.components.TreinoOutlinedButton

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.domain.repository.*
import br.com.treino.domain.usecase.formatWorkoutDurationRange
import br.com.treino.domain.usecase.normalizeExerciseName
import br.com.treino.ui.components.*
import br.com.treino.ui.guides.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgramEditorScreen(programs: ProgramRepository, exercises: ExerciseRepository, id: UUID?, onDone: () -> Unit) {
    val vm: ProgramEditorViewModel = viewModel(factory = simpleViewModelFactory { ProgramEditorViewModel(programs, exercises, id) })
    val state by vm.state.collectAsStateWithLifecycle()
    var selectedWorkout by rememberSaveable { mutableStateOf<String?>(null) }
    var discard by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var chooseExercise by remember { mutableStateOf(false) }
    val guides = rememberExerciseGuides()
    var guideId by rememberSaveable { mutableStateOf<String?>(null) }
    val workout = state.program?.workouts?.firstOrNull { it.id.toString() == selectedWorkout }
    val back = {
        if (!state.busy) {
            if (selectedWorkout != null) selectedWorkout = null
            else if (state.dirty) discard = true else onDone()
        }
    }
    BackHandler { back() }
    LaunchedEffect(state.done) { if (state.done) onDone() }
    EditorFrame(stringResource(if (workout == null) R.string.edit_program else R.string.edit_workout), back, bottomBar = {
        TreinoActionButtons(primaryText = stringResource(if (state.busy) R.string.saving_workout else R.string.save),
            secondaryText = stringResource(R.string.cancel), onPrimary = vm::save, onSecondary = back,
            primaryEnabled = !state.loading && !state.busy, secondaryEnabled = !state.busy,
            modifier = Modifier.padding(16.dp).testTag("program_actions"), primaryModifier = Modifier.testTag("save_program"))
    }) { padding ->
        if (state.loading) LinearProgressIndicator(Modifier.padding(padding).fillMaxWidth())
        state.program?.let { program ->
            if (workout == null) {
                val nextWorkoutName = stringResource(R.string.default_workout_name, program.workouts.size + 1)
                ReorderableList(program.workouts, key = { it.id.toString() }, title = { it.name },
                    onMove = vm::moveWorkout, onRemove = { vm.removeWorkout(it.id) }, onOpen = { selectedWorkout = it.id.toString() },
                    modifier = Modifier.padding(padding), header = {
                        FichaTag(stringResource(R.string.ficha_editor_scope), icon = R.drawable.ficha_list_alt)
                        EditorField(program.name, vm::setName, stringResource(R.string.program_name), Modifier.testTag("program_name"))
                        EditorField(program.description, vm::setDescription, stringResource(R.string.description), singleLine = false)
                        Text(stringResource(R.string.reorder_hint), style = MaterialTheme.typography.bodySmall)
                        if (state.dirty) Text(stringResource(R.string.unsaved_changes), style = MaterialTheme.typography.labelMedium)
                        ErrorText(state.error)
                    }, footer = {
                        Button(onClick = { selectedWorkout = vm.addWorkout(nextWorkoutName).toString() },
                            enabled = !state.busy, modifier = Modifier.fillMaxWidth().testTag("add_workout")) { Text(stringResource(R.string.add_workout)) }
                        if (id != null) TextButton(onClick = { delete = true }, enabled = !state.busy) { Text(stringResource(R.string.delete_program)) }
                    }) { w ->
                    Text(w.name, style = MaterialTheme.typography.titleMedium)
                    Text(pluralStringResource(R.plurals.exercise_count, w.exercises.size, w.exercises.size))
                }
            } else {
                val names = state.catalog.associateBy { it.id }
                ReorderableList(workout.exercises, key = { it.id.toString() }, title = { names[it.exerciseId]?.displayName.orEmpty() },
                    onMove = { from, to -> vm.moveExercise(workout.id, from, to) },
                    onRemove = { vm.removeExercise(workout.id, it.id) }, onOpen = vm::editExercise,
                    modifier = Modifier.padding(padding), header = {
                        FichaTag(stringResource(R.string.ficha_editor_scope), icon = R.drawable.ficha_list_alt)
                        EditorField(workout.name, { vm.renameWorkout(workout.id, it) }, stringResource(R.string.workout_name), Modifier.testTag("workout_name"))
                        Text(stringResource(R.string.reorder_hint), style = MaterialTheme.typography.bodySmall)
                        if (state.dirty) Text(stringResource(R.string.unsaved_changes), style = MaterialTheme.typography.labelMedium)
                        if (state.exerciseForm == null) ErrorText(state.error)
                    }, footer = {
                        Button(onClick = { chooseExercise = true }, enabled = !state.busy,
                            modifier = Modifier.fillMaxWidth().testTag("add_exercise")) { Text(stringResource(R.string.add_exercise)) }
                    }) { e ->
                    Text(names[e.exerciseId]?.displayName.orEmpty(), style = MaterialTheme.typography.titleMedium)
                    PrescriptionSummary(e)
                }
            }
        } ?: ErrorText(state.error)
    }
    if (discard) ConfirmDialog(R.string.discard_title, R.string.discard_message, R.string.discard,
        onConfirm = { discard = false; onDone() }, onDismiss = { discard = false })
    if (delete) ConfirmDialog(R.string.delete_program, R.string.delete_program_message, R.string.delete,
        onConfirm = { delete = false; vm.delete() }, onDismiss = { delete = false })
    if (chooseExercise && workout != null) {
        ModalBottomSheet(onDismissRequest = { chooseExercise = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            var query by rememberSaveable { mutableStateOf("") }
            val filtered = state.catalog.filter { matchesGuideQuery(it, guides[it.id], query) }
            Column(Modifier.fillMaxWidth().fillMaxHeight(.85f).imePadding()) {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.choose_exercise), style = MaterialTheme.typography.titleLarge)
                    EditorField(query, { query = it }, stringResource(R.string.search_exercises), imeAction=androidx.compose.ui.text.input.ImeAction.Search)
                }
                LazyColumn {
                    if (filtered.isEmpty()) item { EmptyContent(stringResource(R.string.create_exercise_first)) }
                    items(filtered, key = { it.id }) { e ->
                        Row(Modifier.fillMaxWidth().clickable {
                            vm.addExercise(workout.id, e.id); chooseExercise = false
                        }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ExerciseGuideThumbnail(guides[e.id], Modifier.size(56.dp).clip(MaterialTheme.shapes.small))
                            Column(Modifier.weight(1f)) {
                                Text(e.displayName)
                                Text(guideEquipmentName(e.equipment), style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = { guideId = e.id.toString() }) {
                                FichaIcon(R.drawable.ficha_guide, stringResource(R.string.guide_open_named, e.displayName))
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
    guideId?.let { id -> state.catalog.firstOrNull { it.id.toString() == id }?.let { e ->
        ExerciseGuideDialog(e.displayName, guides[e.id], e.equipment, e.notes, onDismiss = { guideId = null })
    } }
    state.exerciseForm?.let { form ->
        if (workout != null) ExercisePrescriptionSheet(form, state.error, vm::updateExerciseForm,
            onSave = { vm.applyExerciseForm(workout.id) }, onDismiss = vm::closeExerciseForm)
    }
}

@Composable
fun PrescriptionSummary(template: WorkoutExerciseTemplate) {
    val first = template.sets.firstOrNull()?.prescription
    val common = first != null && template.sets.all { it.prescription == first && it.setType == SetType.WORKING }
    val prescription = when {
        !common -> pluralStringResource(R.plurals.set_count, template.sets.size, template.sets.size)
        first!!.minDurationSeconds != null -> formatWorkoutDurationRange(first.minDurationSeconds, first.maxDurationSeconds!!)
        first.minReps != null -> stringResource(R.string.reps_range, template.sets.size, first.minReps, first.maxReps!!)
        else -> stringResource(R.string.reps_target, template.sets.size, first.targetReps!!)
    }
    Text(stringResource(R.string.prescription_with_rest, prescription, template.restSeconds), style = MaterialTheme.typography.bodyMedium)
}
