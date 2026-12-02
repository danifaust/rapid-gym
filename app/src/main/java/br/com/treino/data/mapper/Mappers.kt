package br.com.treino.data.mapper

import br.com.treino.data.dao.*
import br.com.treino.data.entity.PrescriptionColumns
import br.com.treino.domain.model.*

fun SetPrescription.toColumns() = PrescriptionColumns(minReps, maxReps, targetReps, minDurationSeconds, maxDurationSeconds)
fun PrescriptionColumns.toDomain() = SetPrescription(minReps, maxReps, targetReps, minDurationSeconds, maxDurationSeconds)

fun ExerciseRow.toDomain() = exercise.let { e ->
    Exercise(e.id, e.displayName, e.normalizedName, e.equipment, e.notes, e.isCustom, e.createdAt, e.updatedAt,
        aliases.sortedWith(compareBy({ it.normalizedAlias }, { it.id })).map {
            ExerciseAlias(it.id, it.exerciseId, it.alias, it.normalizedAlias)
        })
}

fun ProgramRow.toDomain() = program.let { p ->
    Program(p.id, p.name, p.description, p.createdAt, p.updatedAt,
        workouts.sortedBy { it.workout.orderIndex }.map { it.toDomain() })
}

fun WorkoutTemplateRow.toDomain() = workout.let { w ->
    WorkoutTemplate(w.id, w.programId, w.name, w.orderIndex,
        exercises.sortedBy { it.exercise.orderIndex }.map { row -> row.exercise.let { e ->
            WorkoutExerciseTemplate(e.id, e.workoutTemplateId, e.exerciseId, e.orderIndex, e.notes, e.restSeconds,
                row.sets.sortedBy { it.orderIndex }.map { s ->
                    SetTemplate(s.id, s.workoutExerciseTemplateId, s.orderIndex, s.setType, s.prescription.toDomain())
                })
        } })
}

fun SessionRow.toDomain() = session.let { w ->
    WorkoutSession(w.id, w.workoutTemplateId, w.workoutNameSnapshot, w.startedAt, w.finishedAt, w.notes, w.restEndsAt,
        exercises.sortedBy { it.exercise.orderIndex }.map { it.toDomain() }, w.restExpiredAt)
}

fun ExerciseSessionRow.toDomain() = exercise.let { e ->
            ExerciseSession(e.id, e.workoutSessionId, e.exerciseId, e.sourceTemplateId, e.exerciseNameSnapshot,
                e.equipmentSnapshot, e.orderIndex, e.notes, e.restSecondsSnapshot,
                sets.sortedBy { it.orderIndex }.map { s ->
                    SetLog(s.id, s.exerciseSessionId, s.orderIndex, s.setType, s.prescription.toDomain(),
                        s.weightKg, s.reps, s.durationSeconds, s.status, s.completedAt, s.isAdded, s.weightEdited, s.repsEdited, s.durationEdited)
                }, e.isTemporary, e.recordedBeforeReplacement)
}
