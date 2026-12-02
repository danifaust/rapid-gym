package br.com.treino.importexport.exporter

import br.com.treino.domain.model.*
import br.com.treino.importexport.schema.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

class ProgramExporter {
    private val json = Json { prettyPrint = true; encodeDefaults = true; explicitNulls = false }

    fun export(program: Program, catalog: List<Exercise>): String {
        val byId = catalog.associateBy { it.id }
        val workouts = program.workouts.sortedBy { it.orderIndex }.map { w ->
            WorkoutV1(w.name, w.exercises.sortedBy { it.orderIndex }.map { e ->
                val exercise = requireNotNull(byId[e.exerciseId]) { "Exercise missing from catalogue" }
                require(e.sets.isNotEmpty()) { "Empty exercise prescription" }
                val sets = e.sets.sortedBy { it.orderIndex }
                val first = sets.first()
                val compact = sets.all { it.setType == SetType.WORKING && it.prescription == first.prescription }
                val prescription = if (compact) {
                    val p = first.prescription
                    p.validate()
                    PrescriptionV1(JsonPrimitive(sets.size), reps(p), duration(p), e.restSeconds)
                } else {
                    val elements = sets.map { s ->
                        s.prescription.validate()
                        json.encodeToJsonElement(ExplicitSetV1(s.setType.name.lowercase(), reps(s.prescription), duration(s.prescription)))
                    }
                    PrescriptionV1(sets = JsonArray(elements), restSeconds = e.restSeconds)
                }
                WorkoutExerciseV1(ExerciseV1(exercise.displayName, exercise.equipment,
                    exercise.aliases.map { it.alias }, exercise.notes), prescription, e.notes)
            })
        }
        // Device UUIDs, workout history, weights, and settings never enter a shared program.
        return json.encodeToString(ProgramFileV1(program = ProgramV1(program.name, program.description, workouts)))
    }

    private fun duration(p: SetPrescription) = p.minDurationSeconds?.let { BoundsV1(it, p.maxDurationSeconds!!) }
    private fun reps(p: SetPrescription): JsonElement? = when {
        p.minReps != null -> buildJsonObject {
            put("min", p.minReps)
            put("max", p.maxReps!!)
            p.targetReps?.let { put("target", it) }
        }
        p.targetReps != null -> JsonPrimitive(p.targetReps)
        else -> null
    }
}
