package br.com.treino.importexport

import br.com.treino.domain.model.*
import br.com.treino.importexport.backup.*
import java.time.Instant
import java.util.UUID

internal object BackupFixture {
    val at: Instant = Instant.parse("2026-11-11T12:00:00Z")
    fun id(n: Long) = UUID(0, n)
    fun document(active: Boolean = false): BackupDocument {
        val lift = Exercise(id(3), "Supino", "supino", "dumbbell", "Catalogue note", true, at, at,
            listOf(ExerciseAlias(id(4), id(3), "Bench", "bench")))
        val treadmill = Exercise(id(5), "Esteira", "esteira", "treadmill", "", false, at, at)
        val reps = SetPrescription(minReps = 6, maxReps = 10)
        val duration = SetPrescription(minDurationSeconds = 480, maxDurationSeconds = 720)
        val exercises = listOf(
            WorkoutExerciseTemplate(id(6), id(2), lift.id, 0, "Template note", 60, List(3) { SetTemplate(id(7 + it.toLong()), id(6), it, prescription = reps) }),
            WorkoutExerciseTemplate(id(10), id(2), treadmill.id, 1, "", 0, listOf(SetTemplate(id(11), id(10), 0, prescription = duration))))
        val program = Program(id(1), "ABC", "Program notes", at, at, listOf(WorkoutTemplate(id(2), id(1), "Treino A", 0, exercises)))
        val historical = WorkoutSession(id(12), id(2), "Old workout name", at.minusSeconds(3600), at.minusSeconds(1800), "Historical notes", null,
            listOf(ExerciseSession(id(13), id(12), lift.id, id(6), "Old lift name", "machine", 0, "Historical exercise notes", 60,
                List(3) { SetLog(id(14 + it.toLong()), id(13), it, if (it == 0) SetType.WARMUP else SetType.WORKING, reps, 10.0, 10, null,
                    if (it == 0) SetStatus.COMPLETED else SetStatus.SKIPPED, if (it == 0) at.minusSeconds(3500) else null, it == 2) }),
                ExerciseSession(id(17), id(12), treadmill.id, id(10), "Esteira", "treadmill", 1, "", 0,
                    listOf(SetLog(id(18), id(17), 0, SetType.WORKING, duration, null, null, 600, SetStatus.COMPLETED, at.minusSeconds(1900))))))
        val current = WorkoutSession(id(19), id(2), "Treino A", at, null, "Active note", at.plusSeconds(60),
            listOf(ExerciseSession(id(20), id(19), lift.id, id(6), "Supino", "dumbbell", 0, "Active exercise note", 60,
                List(3) { SetLog(id(21 + it.toLong()), id(20), it, SetType.WORKING, reps, if (it == 0) 10.0 else 22.5, if (it == 0) 10 else null,
                    null, if (it == 0) SetStatus.COMPLETED else SetStatus.PENDING, if (it == 0) at else null) })))
        val sessions = if (active) listOf(current, historical) else listOf(historical)
        val flags = sessions.flatMap { it.exercises }.flatMap { it.sets }.associate { set -> set.id to SetEditState(set.id != id(23), set.id != id(23), set.durationSeconds != null) }
        return BackupSnapshot(listOf(program), listOf(treadmill, lift).sortedBy { it.normalizedName }, sessions,
            AppSettings(true, true, WeightUnit.LB, AppTheme.DARK), flags).document(at)
    }
}
