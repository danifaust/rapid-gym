package br.com.treino.ui.programs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.domain.repository.*
import br.com.treino.domain.usecase.*
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class ProgramEditorState(
    val program: Program? = null,
    val catalog: List<Exercise> = emptyList(),
    val loading: Boolean = true,
    val busy: Boolean = false,
    val dirty: Boolean = false,
    val done: Boolean = false,
    val error: Int? = null,
    val exerciseForm: ExerciseTemplateForm? = null,
)

class ProgramEditorViewModel(
    private val programs: ProgramRepository,
    exercises: ExerciseRepository,
    id: UUID?,
) : ViewModel() {
    private val _state = MutableStateFlow(ProgramEditorState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch { exercises.observeExercises().collect { list -> _state.update { it.copy(catalog = list) } } }
        viewModelScope.launch {
            try {
                val now = Instant.ofEpochMilli(System.currentTimeMillis())
                val program = if (id == null) Program(UUID.randomUUID(), "", "", now, now, emptyList())
                    else requireNotNull(programs.getProgram(id))
                _state.update { it.copy(program = program, loading = false) }
            } catch (error: Exception) { failure(error, R.string.load_error) }
        }
    }

    fun setName(value: String) = change { it.copy(name = value) }
    fun setDescription(value: String) = change { it.copy(description = value) }
    fun addWorkout(name: String): UUID {
        val id = UUID.randomUUID()
        change { it.copy(workouts = it.workouts + WorkoutTemplate(id, it.id, name, it.workouts.size, emptyList())) }
        return id
    }
    fun renameWorkout(id: UUID, name: String) = workout(id) { it.copy(name = name) }
    fun removeWorkout(id: UUID) = change { p -> p.copy(workouts = p.workouts.filterNot { it.id == id }.mapIndexed { i, w -> w.copy(orderIndex = i) }) }
    fun moveWorkout(from: Int, to: Int) = change { p -> p.copy(workouts = moveItem(p.workouts, from, to).mapIndexed { i, w -> w.copy(orderIndex = i) }) }
    fun moveExercise(workoutId: UUID, from: Int, to: Int) = workout(workoutId) { w ->
        w.copy(exercises = moveItem(w.exercises, from, to).mapIndexed { i, e -> e.copy(orderIndex = i) })
    }
    fun removeExercise(workoutId: UUID, id: UUID) = workout(workoutId) { w ->
        w.copy(exercises = w.exercises.filterNot { it.id == id }.mapIndexed { i, e -> e.copy(orderIndex = i) })
    }
    fun addExercise(workoutId: UUID, exerciseId: UUID) {
        workout(workoutId) { w ->
            val id = UUID.randomUUID()
            val timed = _state.value.catalog.firstOrNull { it.id == exerciseId }?.equipment == "treadmill"
            val prescription = if (timed) SetPrescription(minDurationSeconds = 480, maxDurationSeconds = 720)
                else SetPrescription(minReps = 6, maxReps = 10)
            val sets = List(if (timed) 1 else 3) { i -> SetTemplate(UUID.randomUUID(), id, i, prescription = prescription) }
            w.copy(exercises = w.exercises + WorkoutExerciseTemplate(id, workoutId, exerciseId,
                w.exercises.size, restSeconds = if (timed) 0 else 60, sets = sets))
        }
    }
    fun editExercise(template: WorkoutExerciseTemplate) {
        _state.update { it.copy(exerciseForm = ExerciseTemplateForm(template.id, template.notes,
            template.restSeconds.toString(), template.sets.map(SetForm::from)), error = null) }
    }
    fun updateExerciseForm(form: ExerciseTemplateForm) { _state.update { it.copy(exerciseForm = form, error = null) } }
    fun closeExerciseForm() { _state.update { it.copy(exerciseForm = null, error = null) } }
    fun applyExerciseForm(workoutId: UUID) {
        try {
            val form = requireNotNull(_state.value.exerciseForm)
            workout(workoutId) { w -> w.copy(exercises = w.exercises.map { if (it.id == form.id) form.applyTo(it) else it }) }
            closeExerciseForm()
        } catch (_: IllegalArgumentException) { _state.update { it.copy(error = R.string.invalid_prescription) } }
    }

    fun save() = persist { programs.saveProgram(requireNotNull(_state.value.program).copy(updatedAt = Instant.ofEpochMilli(System.currentTimeMillis()))) }
    fun delete() = persist { programs.deleteProgram(requireNotNull(_state.value.program).id) }

    private fun persist(write: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try { write(); _state.update { it.copy(busy = false, dirty = false, done = true) }
            } catch (error: Exception) { failure(error, if (error is IllegalArgumentException) R.string.invalid_program else R.string.save_error) }
        }
    }
    private fun failure(error: Exception, message: Int) {
        if (error is CancellationException) throw error
        _state.update { it.copy(loading = false, busy = false, error = message) }
    }
    private fun change(edit: (Program) -> Program) {
        if (_state.value.busy) return
        _state.update { s -> s.program?.let { s.copy(program = edit(it), dirty = true, error = null) } ?: s }
    }
    private fun workout(id: UUID, edit: (WorkoutTemplate) -> WorkoutTemplate) = change { p ->
        p.copy(workouts = p.workouts.map { if (it.id == id) edit(it) else it })
    }
}
