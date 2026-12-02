package br.com.treino.ui.programs

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.treino.R
import br.com.treino.domain.repository.*
import br.com.treino.importexport.AndroidProgramFiles
import br.com.treino.importexport.importer.*
import br.com.treino.importexport.schema.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class ImportUiState(
    val input: String = "", val plan: ProgramImportPlan? = null, val choices: Map<Int, UUID?> = emptyMap(),
    val busy: Boolean = false, val error: Int? = null, val location: String = "", val importedId: UUID? = null,
)

class ImportViewModel(
    private val programs: ProgramRepository,
    private val exercises: ExerciseRepository,
    private val files: AndroidProgramFiles,
    example: Boolean,
    private val bundledNames: () -> Map<UUID,List<String>> = {emptyMap()},
) : ViewModel() {
    private val _state = MutableStateFlow(ImportUiState())
    val state = _state.asStateFlow()
    private val parser = ProgramParser()

    init { if (example) read { files.readExample() } }
    fun setInput(value: String) {
        if (!_state.value.busy) _state.value = ImportUiState(input = value)
    }
    fun readFile(uri: Uri) = read { files.read(uri) }
    private fun read(load: suspend () -> String) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, plan = null) }
        viewModelScope.launch {
            try {
                val input = load()
                prepare(input)
            } catch (error: Exception) { failure(error) }
        }
    }
    fun preview() {
        if (_state.value.busy) return
        val input = _state.value.input
        _state.update { it.copy(busy = true, error = null, plan = null) }
        viewModelScope.launch { try { prepare(input) } catch (error: Exception) { failure(error) } }
    }
    private suspend fun prepare(input: String) {
        val parsed = withContext(Dispatchers.Default) {
            val start = input.removePrefix("\uFEFF").trimStart()
            if (start.startsWith("{") || start.startsWith("[")) parser.parse(input)
            else TextProgramParser().parse(input)
        }
        val catalog = exercises.observeExercises().first()
        val plan = withContext(Dispatchers.Default) { planProgramImport(parsed, catalog,bundledNames()) }
        _state.value = ImportUiState(input = input, plan = plan, choices = plan.defaultChoices)
    }
    fun select(index: Int, id: UUID?) {
        if (!_state.value.busy) _state.update { it.copy(choices = it.choices + (index to id)) }
    }
    fun confirm() {
        val snapshot = _state.value
        if (snapshot.busy || snapshot.importedId != null) return
        val plan = snapshot.plan ?: return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.Default) { plan.materialize(snapshot.choices) }
                programs.importProgram(result.program, result.newExercises, result.expectedCatalog)
                _state.update { it.copy(busy = false, importedId = result.program.id) }
            } catch (error: Exception) { failure(error, confirming = true) }
        }
    }
    private fun failure(error: Exception, confirming: Boolean = false) {
        if (error is CancellationException) throw error
        val resource = when {
            error is ImportValidationException -> when (error.issue) {
                ImportIssue.INVALID_JSON -> R.string.import_invalid_json
                ImportIssue.INVALID_CONTENT -> R.string.import_invalid_content
                ImportIssue.UNSUPPORTED_VERSION -> R.string.import_unsupported_version
                ImportIssue.WRONG_FORMAT -> R.string.import_wrong_format
                ImportIssue.TOO_LARGE -> R.string.import_too_large
            }
            confirming && error is IllegalStateException -> R.string.import_catalog_changed
            confirming -> R.string.save_error
            else -> R.string.file_read_error
        }
        _state.update { it.copy(busy = false, error = resource, location = (error as? ImportValidationException)?.location.orEmpty()) }
    }
}
