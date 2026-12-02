package br.com.treino.ui.exercises

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.domain.repository.ExerciseRepository
import br.com.treino.domain.usecase.normalizeExerciseName
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class ExerciseForm(val original: Exercise?, val name: String, val equipment: String, val notes: String, val aliases: String)
data class ExerciseLibraryState(
    val exercises: List<Exercise> = emptyList(), val query: String = "", val form: ExerciseForm? = null,
    val busy: Boolean = false, val error: Int? = null,
    val allExercises: List<Exercise> = emptyList(),
)

class ExercisesViewModel(private val repository: ExerciseRepository) : ViewModel() {
    private val local = MutableStateFlow(ExerciseLibraryState())
    val state = combine(repository.observeExercises(), local) { exercises, state ->
        val q = normalizeExerciseName(state.query)
        state.copy(allExercises = exercises, exercises = exercises.filter { q in it.normalizedName || q in normalizeExerciseName(it.equipment) ||
            it.aliases.any { alias -> q in alias.normalizedAlias } })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExerciseLibraryState())

    fun search(query: String) { local.update { it.copy(query = query) } }
    fun edit(exercise: Exercise?) {
        local.update { it.copy(form = ExerciseForm(exercise, exercise?.displayName.orEmpty(),
            exercise?.equipment.orEmpty(), exercise?.notes.orEmpty(), exercise?.aliases?.joinToString("\n") { a -> a.alias }.orEmpty()), error = null) }
    }
    fun update(edit: (ExerciseForm) -> ExerciseForm) {
        local.update { state ->
            if (state.busy) state else state.form?.let { state.copy(form = edit(it), error = null) } ?: state
        }
    }
    fun closeForm() { if (!local.value.busy) local.update { it.copy(form = null, error = null) } }
    fun save() {
        if (local.value.busy) return
        val form = local.value.form ?: return
        if (form.name.isBlank()) { local.update { it.copy(error = R.string.name_required) }; return }
        if (form.name.length > 300 || form.equipment.length > 300 || form.notes.length > 10_000 ||
            form.aliases.lines().filter { it.isNotBlank() }.let { it.size > 100 || it.any { alias -> alias.length > 300 } }) {
            local.update { it.copy(error = R.string.invalid_exercise) }; return
        }
        local.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val id = form.original?.id ?: UUID.randomUUID()
                val now = Instant.ofEpochMilli(System.currentTimeMillis())
                val aliases = form.aliases.lines().filter { it.isNotBlank() }.distinctBy(::normalizeExerciseName).map { text ->
                    ExerciseAlias(form.original?.aliases?.firstOrNull { it.alias == text }?.id ?: UUID.randomUUID(),
                        id, text, normalizeExerciseName(text))
                }
                repository.saveExercise(Exercise(id, form.name, normalizeExerciseName(form.name), form.equipment,
                    form.notes, form.original?.isCustom ?: true, form.original?.createdAt ?: now, now, aliases))
                local.update { it.copy(busy = false, form = null) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                local.update { it.copy(busy = false, error = R.string.save_error) }
            }
        }
    }
}
