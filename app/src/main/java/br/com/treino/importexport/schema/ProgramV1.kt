package br.com.treino.importexport.schema

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** Exchange DTOs deliberately do not depend on Room or device-local identifiers. */
@Serializable
data class ProgramFileV1(
    @SerialName("schema_version") val schemaVersion: Int = 1,
    val type: String = "program",
    val program: ProgramV1,
)

@Serializable
data class ProgramV1(val name: String, val description: String = "", val workouts: List<WorkoutV1>, val id: String? = null)

@Serializable
data class WorkoutV1(val name: String, val exercises: List<WorkoutExerciseV1>, val id: String? = null)

@Serializable
data class ExerciseV1(
    val name: String,
    val equipment: String = "",
    val aliases: List<String> = emptyList(),
    val notes: String = "",
    val id: String? = null,
)

@Serializable
data class WorkoutExerciseV1(val exercise: ExerciseV1, val prescription: PrescriptionV1, val notes: String = "", val id: String? = null)

@Serializable
data class PrescriptionV1(
    val sets: JsonElement? = null,
    val reps: JsonElement? = null,
    @SerialName("duration_seconds") val durationSeconds: BoundsV1? = null,
    @SerialName("rest_seconds") val restSeconds: Int = 0,
)

@Serializable
data class BoundsV1(val min: Int, val max: Int, val target: Int? = null)

@Serializable
data class ExplicitSetV1(
    val type: String = "working",
    val reps: JsonElement? = null,
    @SerialName("duration_seconds") val durationSeconds: BoundsV1? = null,
    val id: String? = null,
)
