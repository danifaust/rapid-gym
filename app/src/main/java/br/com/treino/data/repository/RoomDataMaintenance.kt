package br.com.treino.data.repository

import androidx.room.withTransaction
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.entity.*
import br.com.treino.data.mapper.*
import br.com.treino.domain.model.*
import br.com.treino.domain.repository.SettingsRepository
import br.com.treino.importexport.backup.*
import java.time.Clock
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class RestorePreview(val document: BackupDocument, val currentFingerprint: String, val localPrograms: Int, val localSessions: Int, val localActive: Boolean)

class RoomDataMaintenance(private val db: TreinoDatabase, private val settings: SettingsRepository, private val clock: Clock = Clock.systemUTC()) {
    private val mutex = Mutex()
    suspend fun hasPendingSettings(): Boolean = mutex.withLock { db.maintenance().pendingSettings() != null }
    suspend fun recoverSettings() = mutex.withLock { recoverSettingsLocked() }
    private suspend fun recoverSettingsLocked() {
        val row = db.maintenance().pendingSettings() ?: return
        settings.replaceAll(AppSettings(row.vibration, row.sound, WeightUnit.valueOf(row.unit), AppTheme.valueOf(row.theme), row.restTimerEnabled))
        db.maintenance().acknowledgeSettings(row.token)
    }
    private suspend fun snapshot(): BackupSnapshot {
        val savedSettings = db.maintenance().pendingSettings()?.let { AppSettings(it.vibration, it.sound, WeightUnit.valueOf(it.unit), AppTheme.valueOf(it.theme), it.restTimerEnabled) }
            ?: settings.settings.first()
        return BackupSnapshot(db.maintenance().programs().map { it.toDomain() }, db.exercises().getExercises().map { it.toDomain() },
            db.maintenance().sessions().map { it.toDomain() }, savedSettings,
            db.maintenance().sets().associate { it.id to SetEditState(it.weightEdited, it.repsEdited, it.durationEdited) }, db.sessions().getSteps().associate { it.key to it.amount })
    }
    suspend fun export(): BackupDocument = mutex.withLock { db.withTransaction { snapshot().document(clock.instant()) } }
    suspend fun preview(document: BackupDocument): RestorePreview = mutex.withLock {
        BackupCodec.validate(document)
        db.withTransaction {
            val current = snapshot()
            RestorePreview(document, BackupCodec.fingerprint(current), current.programs.size, current.sessions.count { it.finishedAt != null }, current.sessions.any { it.finishedAt == null })
        }
    }
    suspend fun restore(preview: RestorePreview) = mutex.withLock {
        val backup = preview.document
        BackupCodec.validate(backup)
        db.withTransaction {
            val current = snapshot()
            if (current.sessions.any { it.finishedAt == null }) throw BackupException(BackupIssue.ACTIVE_WORKOUT)
            if (BackupCodec.fingerprint(current) != preview.currentFingerprint) throw BackupException(BackupIssue.CHANGED)
            db.sessions().clearSteps()
            db.maintenance().clearSessions()
            db.maintenance().clearPrograms()
            db.maintenance().clearExercises()
            backup.exercises.forEach { RoomExerciseRepository(db).saveExercise(it.model()) }
            backup.programs.forEach { RoomProgramRepository(db).saveProgram(it.model()) }
            backup.sessions.forEach { w ->
                // An expired timer in a restored file must not replay a stale rest alert.
                val deadline = w.restEndsAt?.takeIf { w.finishedAt == null && it > clock.instant() }
                db.sessions().insertSession(WorkoutSessionEntity(w.id, w.templateId, w.name, w.startedAt, w.finishedAt, w.notes, deadline, (w.restExpiredAt ?: w.restEndsAt?.takeIf { it <= clock.instant() })?.takeIf { w.finishedAt == null && it <= clock.instant() }))
                db.sessions().insertExercises(w.exercises.map { ExerciseSessionEntity(it.id, w.id, it.exerciseId, it.templateId, it.name, it.equipment, it.order, it.notes, it.rest, it.temporary, it.recordedBeforeReplacement) })
                w.exercises.forEach { e -> db.sessions().insertSets(e.sets.map { s ->
                    SetLogEntity(s.id, e.id, s.order, SetType.valueOf(s.type), s.prescription.model().toColumns(), s.weightKg, s.reps, s.seconds,
                        SetStatus.valueOf(s.status), s.completedAt, s.added, s.weightEdited, s.repsEdited, s.secondsEdited)
                }) }
            }
            backup.adjustmentSteps.forEach { (key, amount) -> db.sessions().saveStep(AdjustmentStepEntity(key, amount)) }
            val preferences = backup.settings
            db.maintenance().pendingSettings(RestoreSettingsEntity(token = UUID.randomUUID(), vibration = preferences.vibration, sound = preferences.sound, unit = preferences.unit, theme = preferences.theme, restTimerEnabled = preferences.restTimerEnabled))
        }
        try { recoverSettingsLocked() }
        catch (_: Exception) { throw BackupException(BackupIssue.SETTINGS_PENDING) }
    }
    suspend fun deleteFinished(ids: Set<UUID>): Int = mutex.withLock {
        db.withTransaction {
            // Avoid SQLite's bind-parameter limit while keeping all selected deletions atomic.
            ids.toList().chunked(500).sumOf { db.maintenance().deleteFinished(it) }
        }
    }
}
