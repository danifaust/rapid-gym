@file:kotlinx.serialization.UseSerializers(br.com.treino.importexport.backup.UuidText::class, br.com.treino.importexport.backup.InstantText::class)
package br.com.treino.importexport.backup

import br.com.treino.domain.model.*
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.*
import kotlinx.serialization.descriptors.*
import kotlinx.serialization.encoding.*

object UuidText : KSerializer<UUID> {
    override val descriptor = PrimitiveSerialDescriptor("UUID", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: UUID) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): UUID {
        val value = decoder.decodeString()
        require(value.length == 36 && UUID.fromString(value).toString().equals(value, true))
        return UUID.fromString(value)
    }
}
object InstantText : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): Instant = Instant.parse(decoder.decodeString())
}

/** Portable, versioned backup DTOs. No Room entity is serialized. Parentage is represented by nesting. */
@Serializable data class BackupDocument(
    @SerialName("schema_version") val schemaVersion: Int = 3,
    val type: String = "backup",
    @SerialName("created_at") val createdAt: Instant,
    val programs: List<BackupProgram>,
    val exercises: List<BackupExercise>,
    val sessions: List<BackupSession>,
    val settings: BackupSettings,
    val adjustmentSteps: Map<String, Double> = emptyMap(),
)
@Serializable data class BackupSettings(val vibration: Boolean, val sound: Boolean, val unit: String, val theme: String, val restTimerEnabled: Boolean = true) {
    fun model() = AppSettings(vibration, sound, WeightUnit.valueOf(unit), AppTheme.valueOf(theme), restTimerEnabled)
    companion object { fun from(s: AppSettings) = BackupSettings(s.vibrationEnabled, s.timerSoundEnabled, s.weightUnit.name, s.theme.name, s.restTimerEnabled) }
}
@Serializable data class BackupProgram(val id: UUID, val name: String, val description: String, val createdAt: Instant, val updatedAt: Instant, val workouts: List<BackupWorkout>) {
    fun model() = Program(id, name, description, createdAt, updatedAt, workouts.map { it.model(id) })
    companion object { fun from(p: Program) = BackupProgram(p.id, p.name, p.description, p.createdAt, p.updatedAt, p.workouts.map(BackupWorkout::from)) }
}
@Serializable data class BackupWorkout(val id: UUID, val name: String, val order: Int, val exercises: List<BackupTemplateExercise>) {
    fun model(parent: UUID) = WorkoutTemplate(id, parent, name, order, exercises.map { it.model(id) })
    companion object { fun from(w: WorkoutTemplate) = BackupWorkout(w.id, w.name, w.orderIndex, w.exercises.map(BackupTemplateExercise::from)) }
}
@Serializable data class BackupTemplateExercise(val id: UUID, val exerciseId: UUID, val order: Int, val notes: String, val rest: Int, val sets: List<BackupSetTemplate>) {
    fun model(parent: UUID) = WorkoutExerciseTemplate(id, parent, exerciseId, order, notes, rest, sets.map { it.model(id) })
    companion object { fun from(e: WorkoutExerciseTemplate) = BackupTemplateExercise(e.id, e.exerciseId, e.orderIndex, e.notes, e.restSeconds, e.sets.map(BackupSetTemplate::from)) }
}
@Serializable data class BackupPrescription(val minReps: Int?, val maxReps: Int?, val targetReps: Int?, val minSeconds: Int?, val maxSeconds: Int?) {
    fun model() = SetPrescription(minReps, maxReps, targetReps, minSeconds, maxSeconds)
    companion object { fun from(p: SetPrescription) = BackupPrescription(p.minReps, p.maxReps, p.targetReps, p.minDurationSeconds, p.maxDurationSeconds) }
}
@Serializable data class BackupSetTemplate(val id: UUID, val order: Int, val type: String, val prescription: BackupPrescription) {
    fun model(parent: UUID) = SetTemplate(id, parent, order, SetType.valueOf(type), prescription.model())
    companion object { fun from(s: SetTemplate) = BackupSetTemplate(s.id, s.orderIndex, s.setType.name, BackupPrescription.from(s.prescription)) }
}
@Serializable data class BackupExercise(val id: UUID, val name: String, val normalizedName: String, val equipment: String, val notes: String,
    val custom: Boolean, val createdAt: Instant, val updatedAt: Instant, val aliases: List<BackupAlias>) {
    fun model() = Exercise(id, name, normalizedName, equipment, notes, custom, createdAt, updatedAt, aliases.map { ExerciseAlias(it.id, id, it.name, it.normalizedName) })
    companion object { fun from(e: Exercise) = BackupExercise(e.id, e.displayName, e.normalizedName, e.equipment, e.notes, e.isCustom, e.createdAt, e.updatedAt,
        e.aliases.map { BackupAlias(it.id, it.alias, it.normalizedAlias) }) }
}
@Serializable data class BackupAlias(val id: UUID, val name: String, val normalizedName: String)
@Serializable data class BackupSession(val id: UUID, val templateId: UUID?, val name: String, val startedAt: Instant, val finishedAt: Instant?,
    val notes: String, val restEndsAt: Instant?, val exercises: List<BackupExerciseSession>, val restExpiredAt: Instant? = null) {
    fun model() = WorkoutSession(id, templateId, name, startedAt, finishedAt, notes, restEndsAt, exercises.map { it.model(id) }, restExpiredAt)
    companion object { fun from(s: WorkoutSession, edits: Map<UUID, SetEditState>) = BackupSession(s.id, s.workoutTemplateId, s.workoutNameSnapshot,
        s.startedAt, s.finishedAt, s.notes, s.restEndsAt, s.exercises.map { BackupExerciseSession.from(it, edits) }, s.restExpiredAt) }
}
@Serializable data class BackupExerciseSession(val id: UUID, val exerciseId: UUID?, val templateId: UUID?, val name: String, val equipment: String,
    val order: Int, val notes: String, val rest: Int, val sets: List<BackupSetLog>,
    val temporary: Boolean = false, val recordedBeforeReplacement: Boolean = false) {
    fun model(parent: UUID) = ExerciseSession(id, parent, exerciseId, templateId, name, equipment, order, notes, rest, sets.map { it.model(id) }, temporary, recordedBeforeReplacement)
    companion object { fun from(e: ExerciseSession, edits: Map<UUID, SetEditState>) = BackupExerciseSession(e.id, e.exerciseId, e.sourceTemplateId,
        e.exerciseNameSnapshot, e.equipmentSnapshot, e.orderIndex, e.notes, e.restSecondsSnapshot, e.sets.map { BackupSetLog.from(it, edits.getValue(it.id)) }, e.isTemporary, e.recordedBeforeReplacement) }
}
@Serializable data class BackupSetLog(val id: UUID, val order: Int, val type: String, val prescription: BackupPrescription,
    val weightKg: Double?, val reps: Int?, val seconds: Int?, val status: String, val completedAt: Instant?, val added: Boolean,
    val weightEdited: Boolean, val repsEdited: Boolean, val secondsEdited: Boolean) {
    fun model(parent: UUID) = SetLog(id, parent, order, SetType.valueOf(type), prescription.model(), weightKg, reps, seconds, SetStatus.valueOf(status), completedAt, added, weightEdited, repsEdited, secondsEdited)
    companion object { fun from(s: SetLog, edit: SetEditState) = BackupSetLog(s.id, s.orderIndex, s.setType.name, BackupPrescription.from(s.prescriptionSnapshot),
        s.weightKg, s.reps, s.durationSeconds, s.status.name, s.completedAt, s.isAdded, edit.weight, edit.reps, edit.duration) }
}

data class SetEditState(val weight: Boolean, val reps: Boolean, val duration: Boolean)
data class BackupSnapshot(val programs: List<Program>, val exercises: List<Exercise>, val sessions: List<WorkoutSession>, val settings: AppSettings,
    val edits: Map<UUID, SetEditState>, val adjustmentSteps: Map<String, Double> = emptyMap()) {
    fun document(at: Instant) = BackupDocument(createdAt = at, programs = programs.map(BackupProgram::from), exercises = exercises.map(BackupExercise::from),
        sessions = sessions.map { BackupSession.from(it, edits) }, settings = BackupSettings.from(settings), adjustmentSteps = adjustmentSteps)
}
