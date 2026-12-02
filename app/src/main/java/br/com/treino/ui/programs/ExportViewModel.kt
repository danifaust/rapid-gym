package br.com.treino.ui.programs

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.treino.R
import br.com.treino.domain.repository.*
import br.com.treino.importexport.AndroidProgramFiles
import br.com.treino.importexport.exporter.ProgramExporter
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class ExportUiState(val name: String = "", val json: String = "", val busy: Boolean = true, val message: Int? = null)

class ExportViewModel(
    programs: ProgramRepository,
    exercises: ExerciseRepository,
    private val files: AndroidProgramFiles,
    id: UUID,
) : ViewModel() {
    private val _state = MutableStateFlow(ExportUiState())
    val state = _state.asStateFlow()
    private var pendingWrite: Uri? = null
    init {
        viewModelScope.launch {
            try {
                val program = requireNotNull(programs.getProgram(id))
                val catalog = exercises.observeExercises().first()
                val json = withContext(Dispatchers.Default) { ProgramExporter().export(program, catalog) }
                _state.value = ExportUiState(program.name, json, busy = false)
                pendingWrite?.let { pendingWrite = null; write(it) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.value = ExportUiState(busy = false, message = R.string.export_error)
            }
        }
    }
    fun copied() { _state.update { it.copy(message = R.string.json_copied) } }
    fun write(uri: Uri) {
        if (_state.value.json.isEmpty()) {
            if (_state.value.busy) pendingWrite = uri
            return
        }
        if (_state.value.busy) return
        val json = _state.value.json
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            try { files.write(uri, json); _state.update { it.copy(busy = false, message = R.string.file_saved) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.update { it.copy(busy = false, message = R.string.file_write_error) }
            }
        }
    }
    fun share(onReady: (Uri) -> Unit) {
        val snapshot = _state.value
        if (snapshot.busy || snapshot.json.isEmpty()) return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            try {
                val uri = files.prepareShare(snapshot.name, snapshot.json)
                onReady(uri)
                _state.update { it.copy(busy = false) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.update { it.copy(busy = false, message = R.string.share_error) }
            }
        }
    }
}
