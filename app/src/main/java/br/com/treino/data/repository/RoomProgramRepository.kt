package br.com.treino.data.repository

import androidx.room.withTransaction
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.entity.*
import br.com.treino.data.mapper.toColumns
import br.com.treino.data.mapper.toDomain
import br.com.treino.domain.model.Program
import br.com.treino.domain.model.Exercise
import br.com.treino.domain.repository.ProgramRepository
import java.util.UUID
import kotlinx.coroutines.flow.map

class RoomProgramRepository(private val db: TreinoDatabase) : ProgramRepository {
    override fun observePrograms() = db.programs().observePrograms().map { rows -> rows.map { it.toDomain() } }
    override suspend fun getProgram(id: UUID) = db.programs().getProgram(id)?.toDomain()
    override suspend fun deleteProgram(id: UUID) = db.withTransaction { db.programs().deleteProgram(id) }

    override suspend fun importProgram(program: Program, newExercises: List<Exercise>, expectedCatalog: List<Exercise>) {
        db.withTransaction {
            check(db.programs().getProgram(program.id) == null) { "Import must create a new program" }
            val current = db.exercises().getExercises().map { it.toDomain() }.associateBy { it.id }
            check(current == expectedCatalog.associateBy { it.id }) { "Import catalogue changed" }
            require(newExercises.map { it.id }.distinct().size == newExercises.size)
            require(newExercises.none { it.id in current })
            val repository = RoomExerciseRepository(db)
            newExercises.forEach { repository.saveExercise(it) }
            saveProgram(program)
        }
    }

    override suspend fun saveProgram(program: Program) {
        validate(program)
        db.withTransaction {
            val dao = db.programs()
            // UUID collisions may never reparent an existing template from another program.
            program.workouts.forEach { w ->
                require(dao.getWorkout(w.id)?.workout?.programId.let { it == null || it == program.id })
                w.exercises.forEach { e ->
                    require(dao.getExerciseTemplate(e.id)?.workoutTemplateId.let { it == null || it == w.id })
                    e.sets.forEach { s ->
                        require(dao.getSetTemplate(s.id)?.workoutExerciseTemplateId.let { it == null || it == e.id })
                    }
                }
            }
            val original = dao.getProgram(program.id)?.program
            dao.upsertProgram(ProgramEntity(program.id, program.name, program.description,
                original?.createdAt ?: program.createdAt, program.updatedAt))
            dao.vacateWorkouts(program.id)
            dao.removeOtherWorkouts(program.id, program.workouts.map { it.id })
            dao.upsertWorkouts(program.workouts.map { WorkoutTemplateEntity(it.id, it.programId, it.name, it.orderIndex) })
            program.workouts.forEach { w ->
                dao.vacateExercises(w.id)
                dao.removeOtherExercises(w.id, w.exercises.map { it.id })
                dao.upsertExercises(w.exercises.map {
                    WorkoutExerciseTemplateEntity(it.id, it.workoutTemplateId, it.exerciseId, it.orderIndex, it.notes, it.restSeconds)
                })
                w.exercises.forEach { e ->
                    dao.vacateSets(e.id)
                    dao.removeOtherSets(e.id, e.sets.map { it.id })
                    dao.upsertSets(e.sets.map {
                        SetTemplateEntity(it.id, it.workoutExerciseTemplateId, it.orderIndex, it.setType, it.prescription.toColumns())
                    })
                }
            }
        }
    }

    private fun validate(p: Program) {
        require(p.name.isNotBlank() && p.name.length <= 300 && p.description.length <= 10_000)
        require(p.workouts.size <= 100 && p.workouts.sumOf { it.exercises.size } <= 1000)
        require(p.workouts.sumOf { it.exercises.sumOf { e -> e.sets.size } } <= 10_000)
        require(p.updatedAt >= p.createdAt)
        val ids = mutableSetOf<UUID>()
        fun register(id: UUID) { require(ids.add(id)) { "Duplicate template UUID" } }
        fun ordered(indices: List<Int>) { require(indices.sorted() == indices.indices.toList()) { "Order must be contiguous from zero" } }
        ordered(p.workouts.map { it.orderIndex })
        p.workouts.forEach { w ->
            register(w.id)
            require(w.programId == p.id && w.name.isNotBlank() && w.name.length <= 300)
            ordered(w.exercises.map { it.orderIndex })
            w.exercises.forEach { e ->
                register(e.id)
                require(e.workoutTemplateId == w.id && e.restSeconds in 0..86400 && e.notes.length <= 10_000 && e.sets.size <= 100)
                ordered(e.sets.map { it.orderIndex })
                e.sets.forEach { s ->
                    register(s.id)
                    require(s.workoutExerciseTemplateId == e.id)
                    s.prescription.validate()
                }
            }
        }
    }
}
