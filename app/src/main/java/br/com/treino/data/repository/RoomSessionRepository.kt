package br.com.treino.data.repository

import br.com.treino.domain.model.SessionExerciseAddition

import androidx.room.withTransaction
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.entity.*
import br.com.treino.data.mapper.toDomain
import br.com.treino.data.mapper.toColumns
import br.com.treino.domain.model.SetStatus
import br.com.treino.domain.model.SetValueEdit
import br.com.treino.domain.model.SetType
import br.com.treino.domain.model.UndoableWorkoutAction
import br.com.treino.data.dao.SessionRow
import br.com.treino.domain.repository.SessionRepository
import br.com.treino.domain.usecase.durationForConfirmation
import java.time.Clock
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import br.com.treino.domain.repository.SettingsRepository

class RoomSessionRepository(
    private val db: TreinoDatabase,
    private val clock: Clock = Clock.systemUTC(),
    private val settings: SettingsRepository? = null,
) : SessionRepository {
    override fun observeSessions() = db.sessions().observeSessions().map { rows -> rows.map { it.toDomain() } }
    override fun observeActiveSession() = db.sessions().observeActiveSession().map { it?.toDomain() }
    override fun observeSession(id: UUID) = db.sessions().observeSession(id).map { it?.toDomain() }
    override suspend fun getSession(id: UUID) = db.sessions().getSession(id)?.toDomain()
    override suspend fun getPreviousExercise(exerciseId: UUID, excludingSessionId: UUID) =
        db.sessions().getLatestExercise(exerciseId, excludingSessionId)?.toDomain()

    override suspend fun startSession(workoutTemplateId: UUID): UUID = db.withTransaction {
        val dao = db.sessions()
        dao.getActiveSession()?.let {
            check(it.session.workoutTemplateId == workoutTemplateId) { "Another workout is already active" }
            return@withTransaction it.session.id
        }
        val template = requireNotNull(db.programs().getWorkout(workoutTemplateId)) { "Unknown workout" }
        check(template.exercises.isNotEmpty() && template.exercises.all { it.sets.isNotEmpty() }) { "Workout has no prescribed sets" }
        val id = UUID.randomUUID()
        dao.insertSession(WorkoutSessionEntity(id, workoutTemplateId, template.workout.name,
            clock.instant(), null, "", null))
        template.exercises.sortedBy { it.exercise.orderIndex }.forEach { row ->
            val t = row.exercise
            val exercise = requireNotNull(db.exercises().getExercise(t.exerciseId)).exercise
            val previous = dao.getLatestExercise(t.exerciseId, null)?.sets.orEmpty()
                .filter { it.status == SetStatus.COMPLETED }.associateBy { it.orderIndex }
            val exerciseId = UUID.randomUUID()
            dao.insertExercises(listOf(ExerciseSessionEntity(exerciseId, id, exercise.id, t.id,
                exercise.displayName, exercise.equipment, t.orderIndex, t.notes, t.restSeconds)))
            dao.insertSets(row.sets.sortedBy { it.orderIndex }.map { s ->
                val durationBased = s.prescription.minDurationSeconds != null
                val last = previous[s.orderIndex]?.takeIf {
                    it.setType == s.setType && (it.prescription.minDurationSeconds != null) == durationBased
                }
                SetLogEntity(UUID.randomUUID(), exerciseId, s.orderIndex, s.setType, s.prescription,
                    if (durationBased) null else last?.weightKg,
                    if (durationBased) null else last?.reps ?: s.prescription.targetReps,
                    if (durationBased) last?.durationSeconds else null,
                    SetStatus.PENDING, null, false)
            })
        }
        id
    }

    override suspend fun updateSet(id: UUID, weightKg: Double?, reps: Int?, durationSeconds: Int?) = db.withTransaction {
        require(weightKg == null || weightKg.isFinite() && weightKg >= 0)
        require(reps == null || reps >= 0)
        require(durationSeconds == null || durationSeconds >= 0)
        val (set, _) = editableSet(id)
        if (set.prescription.minDurationSeconds != null) {
            require(weightKg == null && reps == null) { "Duration sets cannot contain repetitions or weight" }
        } else {
            require(durationSeconds == null) { "Repetition sets cannot contain duration" }
        }
        val updated = set.copy(weightKg = weightKg, reps = reps, durationSeconds = durationSeconds,
            weightEdited = true, repsEdited = true, durationEdited = true)
        db.sessions().updateSet(updated)
        if (set.prescription.minDurationSeconds != null) repeatIntoFollowingSets(updated, CopyField.DURATION)
        else {
            repeatIntoFollowingSets(updated, CopyField.WEIGHT)
            repeatIntoFollowingSets(updated, CopyField.REPS)
        }
    }

    override suspend fun completeSet(id: UUID) = db.withTransaction {
        val (set, exercise) = editableSet(id)
        // A repeated tap must not restart the timer or overwrite the actual logging time.
        if (set.status == SetStatus.COMPLETED) return@withTransaction
        val timed = set.prescription.minDurationSeconds != null
        val duration = set.prescription.toDomain().durationForConfirmation(set.durationSeconds, set.durationEdited, set.status)
        if (timed) {
            require((duration ?: 0) > 0) { "Enter a duration first" }
        } else {
            require((set.reps ?: 0) > 0) { "Enter repetitions first" }
        }
        recordCompletion(set, exercise, duration, startRest = true)
    }

    override suspend fun completeTimedSet(id: UUID, durationSeconds: Int, startRest: Boolean) = db.withTransaction {
        require(durationSeconds > 0)
        val dao = db.sessions()
        val set = dao.getSet(id)?.takeIf { it.status == SetStatus.PENDING || it.status == SetStatus.ACTIVE }
            ?: return@withTransaction false
        val exercise = dao.getExerciseSession(set.exerciseSessionId) ?: return@withTransaction false
        val workout = dao.getSession(exercise.workoutSessionId) ?: return@withTransaction false
        if (workout.session.finishedAt != null || set.prescription.minDurationSeconds == null) return@withTransaction false
        recordCompletion(set.copy(durationEdited = true), exercise, durationSeconds, startRest)
        true
    }

    private suspend fun recordCompletion(set: SetLogEntity, exercise: ExerciseSessionEntity, duration: Int?, startRest: Boolean) {
        val now = clock.instant()
        val completed = set.copy(durationSeconds = duration, status = SetStatus.COMPLETED, completedAt = now)
        db.sessions().updateSet(completed)
        if (set.prescription.minDurationSeconds != null) repeatIntoFollowingSets(completed, CopyField.DURATION)
        else {
            repeatIntoFollowingSets(completed, CopyField.WEIGHT)
            repeatIntoFollowingSets(completed, CopyField.REPS)
        }
        db.sessions().setRestDeadline(exercise.workoutSessionId,
            if (startRest && exercise.restSecondsSnapshot > 0 && settings?.settings?.first()?.restTimerEnabled != false) now.plusSeconds(exercise.restSecondsSnapshot.toLong()) else null)
    }

    override suspend fun editSet(id: UUID, edit: SetValueEdit) = db.withTransaction {
        val (set, _) = editableSet(id)
        val updated = when (edit) {
            is SetValueEdit.Weight -> {
                require(set.prescription.minDurationSeconds == null)
                require(edit.kilograms == null || edit.kilograms.isFinite() && edit.kilograms >= 0)
                set.copy(weightKg = edit.kilograms, weightEdited = true)
            }
            is SetValueEdit.Repetitions -> {
                require(set.prescription.minDurationSeconds == null)
                require(edit.count == null || edit.count >= 0)
                set.copy(reps = edit.count, repsEdited = true)
            }
            is SetValueEdit.Duration -> {
                require(set.prescription.minDurationSeconds != null)
                require(edit.seconds == null || edit.seconds >= 0)
                set.copy(durationSeconds = edit.seconds, durationEdited = true)
            }
        }
        db.sessions().updateSet(updated)
        repeatIntoFollowingSets(updated, when (edit) {
            is SetValueEdit.Weight -> CopyField.WEIGHT
            is SetValueEdit.Repetitions -> CopyField.REPS
            is SetValueEdit.Duration -> CopyField.DURATION
        })
    }

    private enum class CopyField { WEIGHT, REPS, DURATION }

    /** Carry the nearest preceding value, respecting per-field edits and confirmed results. */
    private suspend fun repeatIntoFollowingSets(source: SetLogEntity, field: CopyField) {
        if (source.setType == SetType.WARMUP) return
        var previous = source
        val following = db.sessions().getSets(source.exerciseSessionId).filter { it.orderIndex > source.orderIndex }
        for (target in following) {
            if (target.setType != source.setType || target.prescription != source.prescription || target.status == SetStatus.SKIPPED) break
            val edited = when (field) {
                CopyField.WEIGHT -> target.weightEdited
                CopyField.REPS -> target.repsEdited
                CopyField.DURATION -> target.durationEdited
            }
            if (target.status == SetStatus.COMPLETED || edited) {
                previous = target
                continue
            }
            val updated = when (field) {
                CopyField.WEIGHT -> target.copy(weightKg = previous.weightKg)
                CopyField.REPS -> target.copy(reps = previous.reps)
                CopyField.DURATION -> target.copy(durationSeconds = previous.durationSeconds)
            }
            db.sessions().updateSet(updated)
            previous = updated
        }
    }

    override suspend fun addExercise(sessionId: UUID, exerciseId: UUID, addition: SessionExerciseAddition, saveToTemplate: Boolean): UUID = db.withTransaction {
        addition.validate()
        val session=requireActiveSession(sessionId)
        val current=requireNotNull(db.sessions().getSession(sessionId))
        require(current.exercises.size<100) { "Workout exercise limit reached" }
        val exercise=requireNotNull(db.exercises().getExercise(exerciseId)).exercise
        val sourceId=if(saveToTemplate) {
            val workout=requireNotNull(session.workoutTemplateId?.let { db.programs().getWorkout(it) }) { "Source workout no longer exists" }
            require(workout.exercises.size<100)
            val id=UUID.randomUUID()
            db.programs().upsertExercises(listOf(WorkoutExerciseTemplateEntity(id,workout.workout.id,exerciseId,
                (workout.exercises.maxOfOrNull { it.exercise.orderIndex } ?: -1)+1,"",addition.restSeconds)))
            db.programs().upsertSets(List(addition.sets) { i -> SetTemplateEntity(UUID.randomUUID(),id,i,SetType.WORKING,addition.prescription.toColumns()) })
            val program=requireNotNull(db.programs().getProgram(workout.workout.programId)).program
            db.programs().upsertProgram(program.copy(updatedAt=maxOf(program.updatedAt,clock.instant())))
            id
        } else null
        val id=UUID.randomUUID()
        db.sessions().insertExercises(listOf(ExerciseSessionEntity(id,sessionId,exerciseId,sourceId,
            exercise.displayName,exercise.equipment,(current.exercises.maxOfOrNull { it.exercise.orderIndex } ?: -1)+1,"",addition.restSeconds,isTemporary=!saveToTemplate)))
        db.sessions().insertSets(List(addition.sets) { i -> SetLogEntity(UUID.randomUUID(),id,i,SetType.WORKING,
            addition.prescription.toColumns(),null,null,null,SetStatus.PENDING,null,false,false,false,false) })
        // Append only. Current values, completed results and the absolute rest deadline stay untouched.
        id
    }

    override suspend fun addSet(exerciseSessionId: UUID): UUID = db.withTransaction {
        val exercise = requireNotNull(db.sessions().getExerciseSession(exerciseSessionId))
        requireActiveSession(exercise.workoutSessionId)
        val sets = db.sessions().getSets(exerciseSessionId)
        require(sets.size < 100)
        val previous = requireNotNull(sets.lastOrNull())
        val id = UUID.randomUUID()
        db.sessions().insertSets(listOf(previous.copy(id = id, orderIndex = previous.orderIndex + 1,
            status = SetStatus.PENDING, completedAt = null, isAdded = true,
            weightEdited = false, repsEdited = false, durationEdited = false)))
        id
    }

    override suspend fun removeAddedSet(id: UUID) = db.withTransaction {
        val (set, _) = editableSet(id)
        require(set.isAdded) { "Only session-added sets can be removed" }
        db.sessions().deleteSet(id)
        db.sessions().vacateSetOrderingGap(set.exerciseSessionId, set.orderIndex)
        db.sessions().closeSetOrderingGap(set.exerciseSessionId)
    }

    override suspend fun adjustRest(sessionId: UUID, deltaSeconds: Int) = db.withTransaction {
        if (settings?.settings?.first()?.restTimerEnabled == false) return@withTransaction
        require(deltaSeconds in -3600..3600)
        val current = requireActiveSession(sessionId).restEndsAt ?: return@withTransaction
        val now = clock.instant()
        val next = current.plusSeconds(deltaSeconds.toLong()).coerceAtMost(now.plusSeconds(86400))
        db.sessions().setRestDeadline(sessionId, next.coerceAtLeast(now))
    }

    override suspend fun skipRest(sessionId: UUID) = db.withTransaction {
        val session = db.sessions().getSession(sessionId)?.session ?: return@withTransaction
        if (session.finishedAt != null) return@withTransaction
        db.sessions().setRestDeadline(sessionId, null)
    }

    override suspend fun consumeRest(sessionId: UUID, expectedDeadline: Instant): Boolean = db.withTransaction {
        val session = db.sessions().getSession(sessionId)?.session ?: return@withTransaction false
        if (session.finishedAt != null || session.restEndsAt != expectedDeadline || expectedDeadline > clock.instant()) return@withTransaction false
        db.sessions().expireRest(sessionId, expectedDeadline)
        true
    }

    private suspend fun requireActiveSession(id: UUID): WorkoutSessionEntity {
        val session = requireNotNull(db.sessions().getSession(id)).session
        check(session.finishedAt == null) { "Finished sessions are immutable" }
        return session
    }

    override suspend fun finishSession(id: UUID, notes: String?) = db.withTransaction {
        val session = requireNotNull(db.sessions().getSession(id)) { "Unknown session" }.session
        if (session.finishedAt != null) return@withTransaction
        db.sessions().skipRemainingSets(id)
        require(notes == null || notes.length <= 10_000)
        db.sessions().finishSession(id, clock.instant(), notes ?: session.notes)
    }

    override suspend fun finishIdleSession(id: UUID, cutoff: Instant, stillIdle: () -> Boolean) = db.withTransaction {
        val dao = db.sessions()
        val row = dao.getSession(id) ?: return@withTransaction false
        val session = row.session
        if (session.finishedAt != null) return@withTransaction false
        val lastSet = row.exercises.asSequence().flatMap { it.sets.asSequence() }
            .filter { it.status == SetStatus.COMPLETED }
            .mapNotNull { it.completedAt }.maxOrNull()
        val finishedAt = maxOf(session.startedAt, lastSet ?: session.startedAt)
        if (finishedAt > cutoff || !stillIdle()) return@withTransaction false
        dao.skipRemainingSets(id)
        dao.finishSession(id, finishedAt, session.notes)
        true
    }

    override suspend fun updateSessionNotes(id: UUID, notes: String) = db.withTransaction {
        require(notes.length <= 10_000)
        requireActiveSession(id)
        db.sessions().updateNotes(id, notes)
    }

    override suspend fun updateExerciseNotes(id: UUID, notes: String) = db.withTransaction {
        require(notes.length <= 10_000)
        val exercise = requireNotNull(db.sessions().getExerciseSession(id))
        requireActiveSession(exercise.workoutSessionId)
        db.sessions().updateExercise(exercise.copy(notes = notes))
    }

    override suspend fun replaceExercise(id: UUID, exerciseId: UUID, futureTemplate: Boolean) = db.withTransaction {
        val dao = db.sessions()
        val current = requireNotNull(dao.getExerciseSession(id))
        requireActiveSession(current.workoutSessionId)
        require(!current.recordedBeforeReplacement)
        val replacement = requireNotNull(db.exercises().getExercise(exerciseId)).exercise
        require(exerciseId != current.exerciseId)
        val sets = dao.getSets(id)
        val pending = sets.filter { it.status == SetStatus.PENDING || it.status == SetStatus.ACTIVE }
        require(pending.isNotEmpty()) { "No pending sets to replace" }
        if (futureTemplate) {
            val template = requireNotNull(current.sourceTemplateId?.let { db.programs().getExerciseTemplate(it) }) { "Source template no longer exists" }
            db.programs().upsertExercises(listOf(template.copy(exerciseId = exerciseId)))
            val workout = requireNotNull(db.programs().getWorkout(template.workoutTemplateId)).workout
            val program = requireNotNull(db.programs().getProgram(workout.programId)).program
            db.programs().upsertProgram(program.copy(updatedAt = maxOf(program.updatedAt, clock.instant())))
        }
        val recorded = sets.filterNot { it in pending }
        val target = if (recorded.isEmpty()) current.copy(exerciseId = exerciseId,
            exerciseNameSnapshot = replacement.displayName, equipmentSnapshot = replacement.equipment, isTemporary = !futureTemplate)
        else {
            // Keep completed results attached to their original exercise, and insert a fresh block for the remainder.
            val rows = requireNotNull(dao.getSession(current.workoutSessionId)).exercises.map { it.exercise }
            dao.vacateExerciseOrder(current.workoutSessionId)
            rows.forEach { row -> dao.updateExercise(when {
                row.id == current.id -> row.copy(sourceTemplateId = null, recordedBeforeReplacement = true)
                row.orderIndex > current.orderIndex -> row.copy(orderIndex = row.orderIndex + 1)
                else -> row
            }) }
            dao.deleteExerciseSets(id)
            dao.insertSets(recorded.mapIndexed { index, set -> set.copy(orderIndex = index) })
            current.copy(id = UUID.randomUUID(), exerciseId = exerciseId, exerciseNameSnapshot = replacement.displayName,
                equipmentSnapshot = replacement.equipment, orderIndex = current.orderIndex + 1, isTemporary = !futureTemplate)
                .also { dao.insertExercises(listOf(it)) }
        }
        if (recorded.isEmpty()) { dao.updateExercise(target); dao.deleteExerciseSets(id) }
        dao.insertSets(pending.mapIndexed { index, set -> set.copy(id = UUID.randomUUID(), exerciseSessionId = target.id, orderIndex = index,
            weightKg = null, reps = null, durationSeconds = null, status = SetStatus.PENDING, completedAt = null,
            weightEdited = false, repsEdited = false, durationEdited = false) })
        // The rest belongs to the last completed set, which remains recorded; replacing pending sets does not restart it.
    }

    override suspend fun moveExercise(id: UUID, destination: Int) = db.withTransaction {
        val exercise = requireNotNull(db.sessions().getExerciseSession(id))
        requireActiveSession(exercise.workoutSessionId)
        val rows = requireNotNull(db.sessions().getSession(exercise.workoutSessionId)).exercises.sortedBy { it.exercise.orderIndex }.map { it.exercise }
        require(destination in rows.indices)
        val ordered = rows.toMutableList().apply { add(destination, removeAt(indexOfFirst { it.id == id })) }
        db.sessions().vacateExerciseOrder(exercise.workoutSessionId)
        ordered.forEachIndexed { index, row -> db.sessions().updateExercise(row.copy(orderIndex = index)) }
    }

    override suspend fun reorderExercises(sessionId: UUID, orderedIds: List<UUID>) = db.withTransaction {
        requireActiveSession(sessionId)
        val rows=requireNotNull(db.sessions().getSession(sessionId)).exercises.map {it.exercise}
        require(orderedIds.size==rows.size && orderedIds.toSet()==rows.map {it.id}.toSet()) {"Exercise list changed"}
        val byId=rows.associateBy {it.id}
        db.sessions().vacateExerciseOrder(sessionId)
        orderedIds.forEachIndexed {index,id->db.sessions().updateExercise(byId.getValue(id).copy(orderIndex=index))}
    }

    override suspend fun removeExercise(id: UUID) = db.withTransaction {
        val exercise = requireNotNull(db.sessions().getExerciseSession(id))
        requireActiveSession(exercise.workoutSessionId)
        val rows = requireNotNull(db.sessions().getSession(exercise.workoutSessionId)).exercises
        require(rows.size > 1) { "Keep at least one exercise" }
        if (db.sessions().getSets(id).any { it.status == SetStatus.COMPLETED }) db.sessions().setRestDeadline(exercise.workoutSessionId, null)
        db.sessions().deleteExercise(id)
        db.sessions().vacateExerciseOrder(exercise.workoutSessionId)
        rows.filterNot { it.exercise.id == id }.sortedBy { it.exercise.orderIndex }.forEachIndexed { index, row ->
            db.sessions().updateExercise(row.exercise.copy(orderIndex = index))
        }
    }

    private suspend fun editableSet(id: UUID): Pair<SetLogEntity, ExerciseSessionEntity> {
        val set = requireNotNull(db.sessions().getSet(id)) { "Unknown set" }
        val exercise = requireNotNull(db.sessions().getExerciseSession(set.exerciseSessionId))
        val workout = requireNotNull(db.sessions().getSession(exercise.workoutSessionId))
        check(workout.session.finishedAt == null) { "Finished sessions are immutable" }
        return set to exercise
    }

    override suspend fun uncompleteSet(id: UUID) = db.withTransaction {
        val (set, _) = editableSet(id)
        require(set.status == SetStatus.COMPLETED)
        db.sessions().updateSet(set.copy(status = SetStatus.PENDING, completedAt = null,
            weightEdited = true, repsEdited = true, durationEdited = true))
        // Deliberately preserve the current rest timer.
    }

    override suspend fun discardSession(id: UUID) = db.withTransaction {
        requireActiveSession(id)
        db.sessions().discardSession(id)
        undoRecords.entries.removeAll { it.value.before.session.id == id }
        Unit
    }

    override fun observeAdjustmentSteps() = db.sessions().observeSteps().map { rows -> rows.associate { it.key to it.amount } }
    override suspend fun saveAdjustmentStep(key: String, amount: Double) {
        require(key.length <= 100 && amount.isFinite() && amount > 0)
        db.sessions().saveStep(AdjustmentStepEntity(key, amount))
    }

    private data class UndoRecord(val before: SessionRow, val after: SessionRow, val expiresAt: Instant)
    private val undoRecords = linkedMapOf<UUID, UndoRecord>()
    override suspend fun performUndoable(sessionId: UUID, action: UndoableWorkoutAction): UUID = db.withTransaction {
        requireActiveSession(sessionId)
        val before = requireNotNull(db.sessions().getSession(sessionId))
        when (action) {
            is UndoableWorkoutAction.RemoveExtra -> {
                require(before.exercises.any { e -> e.sets.any { it.id == action.setId } })
                removeAddedSet(action.setId)
            }
            is UndoableWorkoutAction.Uncomplete -> {
                require(before.exercises.any { e -> e.sets.any { it.id == action.setId } })
                uncompleteSet(action.setId)
            }
            is UndoableWorkoutAction.Replace -> {
                require(before.exercises.any { it.exercise.id == action.exerciseId })
                replaceExercise(action.exerciseId, action.replacementId, false)
            }
        }
        val after = requireNotNull(db.sessions().getSession(sessionId))
        while (undoRecords.size >= 20) undoRecords.remove(undoRecords.keys.first())
        UUID.randomUUID().also { undoRecords[it] = UndoRecord(before, after, clock.instant().plusSeconds(120)) }
    }

    override suspend fun undo(token: UUID): Boolean = db.withTransaction {
        val record = undoRecords.remove(token) ?: return@withTransaction false
        if (clock.instant() > record.expiresAt) return@withTransaction false
        val dao = db.sessions()
        val current = dao.getSession(record.before.session.id) ?: return@withTransaction false
        if (current.session.finishedAt != null) return@withTransaction false
        val beforeE = record.before.exercises.associate { it.exercise.id to it.exercise }
        val afterE = record.after.exercises.associate { it.exercise.id to it.exercise }
        val currentE = current.exercises.associate { it.exercise.id to it.exercise }
        val beforeS = record.before.exercises.flatMap { it.sets }.associateBy { it.id }
        val afterS = record.after.exercises.flatMap { it.sets }.associateBy { it.id }
        val currentS = current.exercises.flatMap { it.sets }.associateBy { it.id }
        val changedE = (beforeE.keys + afterE.keys).filter { beforeE[it] != afterE[it] }.toSet()
        val changedS = (beforeS.keys + afterS.keys).filter { beforeS[it] != afterS[it] }.toSet()
        val orderOnlyE = changedE.filter { key -> beforeE[key]?.let { b -> afterE[key]?.let { a -> b.copy(orderIndex = a.orderIndex) == a } } == true }.toSet()
        val orderOnlyS = changedS.filter { key -> beforeS[key]?.let { b -> afterS[key]?.let { a -> b.copy(orderIndex = a.orderIndex) == a } } == true }.toSet()
        // Compare only rows this action touched. Later edits elsewhere remain intact; conflicting edits are never overwritten.
        if (changedE.any { if (it in orderOnlyE) currentE[it]?.orderIndex != afterE[it]?.orderIndex else currentE[it] != afterE[it] } ||
            changedS.any { if (it in orderOnlyS) currentS[it]?.orderIndex != afterS[it]?.orderIndex || currentS[it]?.exerciseSessionId != afterS[it]?.exerciseSessionId else currentS[it] != afterS[it] }) return@withTransaction false
        val removedE = changedE.filter { it !in beforeE }.toSet()
        if (removedE.any { id -> currentS.values.filter { it.exerciseSessionId == id }.toSet() != afterS.values.filter { it.exerciseSessionId == id }.toSet() }) return@withTransaction false
        val desiredE = currentE.toMutableMap().apply { changedE.forEach { id -> if (id in beforeE) put(id, if (id in orderOnlyE) currentE.getValue(id).copy(orderIndex = beforeE.getValue(id).orderIndex) else beforeE.getValue(id)) else remove(id) } }
        val desiredS = currentS.toMutableMap().apply { changedS.forEach { id -> if (id in beforeS) put(id, if (id in orderOnlyS) currentS.getValue(id).copy(orderIndex = beforeS.getValue(id).orderIndex) else beforeS.getValue(id)) else remove(id) } }
        if (desiredE.values.map { it.orderIndex }.distinct().size != desiredE.size) return@withTransaction false
        if (desiredS.values.groupBy { it.exerciseSessionId }.any { (_, rows) -> rows.map { it.orderIndex }.distinct().size != rows.size }) return@withTransaction false
        removedE.forEach { dao.deleteExercise(it) }
        dao.vacateExerciseOrder(current.session.id)
        desiredE.values.forEach { row -> if (row.id in currentE) dao.updateExercise(row) else dao.insertExercises(listOf(row)) }
        val parents = changedS.mapNotNull { beforeS[it]?.exerciseSessionId ?: afterS[it]?.exerciseSessionId }.toSet() - removedE
        parents.forEach { parent ->
            dao.deleteExerciseSets(parent)
            dao.insertSets(desiredS.values.filter { it.exerciseSessionId == parent }.sortedBy { it.orderIndex })
        }
        true
    }
}
