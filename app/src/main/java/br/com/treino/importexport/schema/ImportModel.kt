package br.com.treino.importexport.schema

import br.com.treino.domain.model.SetPrescription
import br.com.treino.domain.model.SetType

data class ImportedProgram(val name: String, val description: String, val workouts: List<ImportedWorkout>)
data class ImportedWorkout(val name: String, val exercises: List<ImportedWorkoutExercise>)
data class ImportedExercise(val name: String, val equipment: String, val notes: String, val aliases: List<String>)
data class ImportedWorkoutExercise(
    val exercise: ImportedExercise, val notes: String, val restSeconds: Int, val sets: List<ImportedSet>,
)
data class ImportedSet(val type: SetType, val prescription: SetPrescription)

enum class ImportIssue { INVALID_JSON, UNSUPPORTED_VERSION, WRONG_FORMAT, INVALID_CONTENT, TOO_LARGE }
class ImportValidationException(val issue: ImportIssue, val location: String = "") : IllegalArgumentException(issue.name)
