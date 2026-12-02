package br.com.treino.ui

import br.com.treino.domain.model.*
import br.com.treino.domain.repository.*
import java.util.UUID
import kotlinx.coroutines.flow.*

internal class TestExercises(initial: List<Exercise> = emptyList()) : ExerciseRepository {
    val rows = MutableStateFlow(initial)
    override fun observeExercises(): Flow<List<Exercise>> = rows
    override suspend fun getExercise(id: UUID) = rows.value.firstOrNull { it.id == id }
    override suspend fun saveExercise(exercise: Exercise) { rows.update { it.filterNot { e -> e.id == exercise.id } + exercise } }
    override suspend fun ensureBuiltIns(exercises: List<Exercise>) { rows.update { old -> old + exercises.filter { e -> old.none { it.id == e.id } } } }
}

internal class TestPrograms : ProgramRepository {
    val rows = MutableStateFlow<List<Program>>(emptyList())
    var importedExercises: List<Exercise> = emptyList()
    override fun observePrograms(): Flow<List<Program>> = rows
    override suspend fun getProgram(id: UUID) = rows.value.firstOrNull { it.id == id }
    override suspend fun saveProgram(program: Program) { rows.update { it.filterNot { p -> p.id == program.id } + program } }
    override suspend fun deleteProgram(id: UUID) { rows.update { it.filterNot { p -> p.id == id } } }
    override suspend fun importProgram(program: Program, newExercises: List<Exercise>, expectedCatalog: List<Exercise>) {
        importedExercises = newExercises
        saveProgram(program)
    }
}

internal class TestSettings(initial: AppSettings = AppSettings(vibrationEnabled = false, timerSoundEnabled = false)) : SettingsRepository {
    private val values = MutableStateFlow(initial)
    override val settings: Flow<AppSettings> = values
    override suspend fun setRestTimerEnabled(enabled: Boolean) { values.update { it.copy(restTimerEnabled = enabled) } }
    override suspend fun setVibrationEnabled(enabled: Boolean) { values.update { it.copy(vibrationEnabled = enabled) } }
    override suspend fun setTimerSoundEnabled(enabled: Boolean) { values.update { it.copy(timerSoundEnabled = enabled) } }
    override suspend fun setWeightUnit(unit: WeightUnit) { values.update { it.copy(weightUnit = unit) } }
    override suspend fun setTheme(theme: AppTheme) { values.update { it.copy(theme = theme) } }
    override suspend fun replaceAll(settings: AppSettings) { values.value = settings }
}
