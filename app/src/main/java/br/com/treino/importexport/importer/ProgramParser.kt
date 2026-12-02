package br.com.treino.importexport.importer

import br.com.treino.domain.model.*
import br.com.treino.importexport.migration.ImportMigrations
import br.com.treino.importexport.schema.*
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.*

const val MAX_PROGRAM_BYTES = 2 * 1024 * 1024

class ProgramParser {
    private val json = Json { ignoreUnknownKeys = false }

    fun parse(input: String): ImportedProgram {
        if (input.toByteArray(Charsets.UTF_8).size > MAX_PROGRAM_BYTES) fail(ImportIssue.TOO_LARGE)
        try {
            val root = json.parseToJsonElement(input.removePrefix("\uFEFF")) as? JsonObject
                ?: fail(ImportIssue.INVALID_JSON)
            val file = json.decodeFromJsonElement<ProgramFileV1>(ImportMigrations.toCurrent(root))
            val p = file.program
            name(p.name, "program.name")
            check(p.description.length <= 10_000, "program.description")
            check(p.workouts.size <= 100, "program.workouts")
            var totalExercises = 0
            var totalSets = 0
            val workouts = p.workouts.mapIndexed { wi, w ->
                val wp = "program.workouts[$wi]"
                name(w.name, "$wp.name")
                totalExercises += w.exercises.size
                check(totalExercises <= 1_000, "$wp.exercises")
                ImportedWorkout(w.name, w.exercises.mapIndexed { ei, e ->
                    val ep = "$wp.exercises[$ei]"
                    name(e.exercise.name, "$ep.exercise.name")
                    check(e.exercise.equipment.length <= 300 && e.exercise.notes.length <= 10_000 && e.notes.length <= 10_000, ep)
                    check(e.exercise.aliases.size <= 100, "$ep.exercise.aliases")
                    e.exercise.aliases.forEach { name(it, "$ep.exercise.aliases") }
                    check(e.prescription.restSeconds in 0..86400, "$ep.prescription.rest_seconds")
                    val sets = expand(e.prescription, "$ep.prescription")
                    totalSets += sets.size
                    check(totalSets <= 10_000, "$ep.prescription.sets")
                    ImportedWorkoutExercise(ImportedExercise(e.exercise.name, e.exercise.equipment,
                        e.exercise.notes, e.exercise.aliases.distinct()), e.notes, e.prescription.restSeconds, sets)
                })
            }
            return ImportedProgram(p.name, p.description, workouts)
        } catch (error: ImportValidationException) { throw error
        } catch (_: SerializationException) { fail(ImportIssue.INVALID_JSON)
        } catch (_: IllegalArgumentException) { fail(ImportIssue.INVALID_CONTENT) }
    }

    fun expand(p: PrescriptionV1, path: String = "prescription"): List<ImportedSet> {
        val sets = p.sets
        if (sets is JsonArray) {
            check(p.reps == null && p.durationSeconds == null, path)
            check(sets.size in 1..100, "$path.sets")
            return sets.mapIndexed { index, element ->
                val set = json.decodeFromJsonElement<ExplicitSetV1>(element)
                val type = when (set.type) {
                    "working" -> SetType.WORKING
                    "warmup" -> SetType.WARMUP
                    else -> fail(ImportIssue.INVALID_CONTENT, "$path.sets[$index].type")
                }
                ImportedSet(type, prescription(set.reps, set.durationSeconds, "$path.sets[$index]"))
            }
        }
        val count = if (sets == null && p.durationSeconds != null) 1
            else (sets as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
                ?: fail(ImportIssue.INVALID_CONTENT, "$path.sets")
        check(count in 1..100, "$path.sets")
        val prescription = prescription(p.reps, p.durationSeconds, path)
        return List(count) { ImportedSet(SetType.WORKING, prescription) }
    }

    private fun prescription(reps: JsonElement?, duration: BoundsV1?, path: String): SetPrescription {
        check((reps != null).xor(duration != null), path)
        val p = if (duration != null) {
            check(duration.target == null, "$path.duration_seconds")
            SetPrescription(minDurationSeconds = duration.min, maxDurationSeconds = duration.max)
        } else if (reps is JsonPrimitive && !reps.isString) {
            SetPrescription(targetReps = reps.intOrNull ?: fail(ImportIssue.INVALID_CONTENT, "$path.reps"))
        } else {
            val range = json.decodeFromJsonElement<BoundsV1>(reps ?: fail(ImportIssue.INVALID_CONTENT, "$path.reps"))
            SetPrescription(minReps = range.min, maxReps = range.max, targetReps = range.target)
        }
        try { p.validate() } catch (_: IllegalArgumentException) { fail(ImportIssue.INVALID_CONTENT, path) }
        return p
    }

    private fun name(value: String, path: String) = check(value.isNotBlank() && value.length <= 300, path)
    private fun check(valid: Boolean, path: String) { if (!valid) fail(ImportIssue.INVALID_CONTENT, path) }
    private fun fail(issue: ImportIssue, path: String = ""): Nothing = throw ImportValidationException(issue, path)
}
