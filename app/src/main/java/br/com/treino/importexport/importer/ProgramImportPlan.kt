package br.com.treino.importexport.importer

import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.normalizeExerciseName
import br.com.treino.importexport.schema.*
import java.time.Instant
import java.util.UUID

data class ImportEntry(val exercise: ImportedExercise, val match: ExerciseMatch)
data class ProgramImportPlan(val program: ImportedProgram, val entries: List<ImportEntry>, val catalog: List<Exercise>) {
    val defaultChoices: Map<Int, UUID?> get() = entries.mapIndexed { index, e -> index to e.match.automatic?.id }.toMap()

    fun materialize(choices: Map<Int, UUID?>, now: Instant = Instant.now()): MaterializedImport {
        val timestamp = Instant.ofEpochMilli(now.toEpochMilli())
        require(choices.keys == entries.indices.toSet()) { "All exercises must be reviewed" }
        val newExercises = mutableListOf<Exercise>()
        val mapping = entries.mapIndexed { index, entry ->
            val selected = choices[index]
            val id = if (selected != null) {
                // Selecting a fuzzy suggestion is an explicit user decision; it is never the default.
                require(entry.match.candidates.any { it.id == selected })
                selected
            } else {
                val newId = UUID.randomUUID()
                val e = entry.exercise
                newExercises += Exercise(newId, e.name, normalizeExerciseName(e.name), e.equipment,
                    e.notes, true, timestamp, timestamp, e.aliases.map {
                        ExerciseAlias(UUID.randomUUID(), newId, it, normalizeExerciseName(it))
                    })
                newId
            }
            entry.exercise to id
        }.toMap()
        val programId = UUID.randomUUID()
        val workouts = program.workouts.mapIndexed { wi, workout ->
            val workoutId = UUID.randomUUID()
            WorkoutTemplate(workoutId, programId, workout.name, wi, workout.exercises.mapIndexed { ei, e ->
                val exerciseTemplateId = UUID.randomUUID()
                WorkoutExerciseTemplate(exerciseTemplateId, workoutId, mapping.getValue(e.exercise), ei,
                    e.notes, e.restSeconds, e.sets.mapIndexed { si, s ->
                        SetTemplate(UUID.randomUUID(), exerciseTemplateId, si, s.type, s.prescription)
                    })
            })
        }
        return MaterializedImport(Program(programId, program.name, program.description, timestamp, timestamp, workouts), newExercises, catalog)
    }
}

data class MaterializedImport(val program: Program, val newExercises: List<Exercise>, val expectedCatalog: List<Exercise>)

fun planProgramImport(program: ImportedProgram, catalog: List<Exercise>, bundledNames:Map<UUID,List<String>> = emptyMap()): ProgramImportPlan {
    val matcher = ExerciseMatcher(bundledNames)
    val entries = program.workouts.flatMap { it.exercises }.map { it.exercise }.distinct()
        .map { ImportEntry(it, matcher.match(it, catalog)) }
    return ProgramImportPlan(program, entries, catalog.toList())
}
