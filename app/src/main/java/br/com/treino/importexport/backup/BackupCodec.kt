package br.com.treino.importexport.backup

import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.normalizeExerciseName
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

const val MAX_BACKUP_BYTES = 16 * 1024 * 1024
class BackupException(val issue: BackupIssue) : IllegalArgumentException(issue.name)
enum class BackupIssue { TOO_LARGE, INVALID, UNSUPPORTED, ACTIVE_WORKOUT, CHANGED, SETTINGS_PENDING }

object BackupCodec {
    private val json = Json { encodeDefaults = true; explicitNulls = true; ignoreUnknownKeys = false }
    fun encode(document: BackupDocument): String { validate(document); return json.encodeToString(document).also { checkSize(it) } }
    fun decode(text: String): BackupDocument {
        checkSize(text)
        try {
            var depth = 0; var quoted = false; var escape = false
            text.forEach { c ->
                if (escape) escape = false
                else if (quoted && c == '\\') escape = true
                else if (c == '"') quoted = !quoted
                else if (!quoted) {
                    if (c == '{' || c == '[') { depth++; require(depth <= 32) }
                    if (c == '}' || c == ']') depth--
                }
            }
            val root = json.parseToJsonElement(text.removePrefix("\uFEFF")).jsonObject
            if (root["type"]?.jsonPrimitive?.content != "backup" || root["schema_version"]?.jsonPrimitive?.int !in 1..3)
                throw BackupException(BackupIssue.UNSUPPORTED)
            return json.decodeFromJsonElement<BackupDocument>(root).also(::validate)
        } catch (e: BackupException) { throw e
        } catch (_: Exception) { throw BackupException(BackupIssue.INVALID) }
    }
    fun fingerprint(snapshot: BackupSnapshot): String = MessageDigest.getInstance("SHA-256")
        .digest(encode(snapshot.document(Instant.EPOCH)).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    private fun checkSize(text: String) { if (text.length > MAX_BACKUP_BYTES || text.toByteArray(Charsets.UTF_8).size > MAX_BACKUP_BYTES) throw BackupException(BackupIssue.TOO_LARGE) }

    fun validate(b: BackupDocument) {
        try {
            require(b.schemaVersion in 1..3 && b.type == "backup")
            b.createdAt.toEpochMilli()
            b.settings.model()
            require(b.adjustmentSteps.size <= 100_000)
            b.adjustmentSteps.forEach { (key, amount) ->
                val parts = key.split(":")
                require(parts.size == 3 && parts[0].length == 36 && UUID.fromString(parts[0]).toString() == parts[0])
                require(parts[1] in setOf("WEIGHT", "REPS", "DURATION") && parts[2] in setOf("KG", "LB"))
                require(amount.isFinite() && amount > 0 && amount <= 30)
            }
            require(b.programs.size <= 1000 && b.exercises.size <= 50_000 && b.sessions.size <= 50_000)
            require(b.sessions.count { it.finishedAt == null } <= 1)
            val ids = mutableMapOf<String, MutableSet<UUID>>()
            fun register(table: String, id: UUID) { require(ids.getOrPut(table) { mutableSetOf() }.add(id)) }
            fun name(s: String) { require(s.isNotBlank() && s.length <= 300) }
            fun note(s: String) { require(s.length <= 10_000) }
            fun timestamp(t: Instant?) { t?.toEpochMilli() }
            fun order(values: List<Int>) { require(values.sorted() == values.indices.toList()) }
            b.exercises.forEach { e ->
                register("exercise", e.id); name(e.name); require(e.equipment.length <= 300); note(e.notes)
                timestamp(e.createdAt); timestamp(e.updatedAt)
                require(e.normalizedName == normalizeExerciseName(e.name) && e.updatedAt >= e.createdAt && e.aliases.size <= 100)
                e.aliases.forEach { a -> register("alias", a.id); name(a.name); require(a.normalizedName == normalizeExerciseName(a.name)) }
            }
            val catalogue = b.exercises.map { it.id }.toSet()
            b.programs.forEach { p ->
                register("program", p.id); name(p.name); note(p.description); require(p.updatedAt >= p.createdAt && p.workouts.size <= 100)
                timestamp(p.createdAt); timestamp(p.updatedAt)
                require(p.workouts.sumOf { it.exercises.size } <= 1000 && p.workouts.sumOf { it.exercises.sumOf { e -> e.sets.size } } <= 10_000)
                order(p.workouts.map { it.order })
                p.workouts.forEach { w ->
                    register("workout", w.id); name(w.name); order(w.exercises.map { it.order })
                    w.exercises.forEach { e ->
                        register("template", e.id); require(e.exerciseId in catalogue && e.rest in 0..86400 && e.sets.size <= 100); note(e.notes)
                        order(e.sets.map { it.order }); e.sets.forEach { s -> register("setTemplate", s.id); SetType.valueOf(s.type); s.prescription.model().validate() }
                    }
                }
            }
            require(b.sessions.sumOf { it.exercises.sumOf { e -> e.sets.size } } <= 200_000)
            b.sessions.forEach { s ->
                register("session", s.id); name(s.name); note(s.notes)
                timestamp(s.startedAt); timestamp(s.finishedAt); timestamp(s.restEndsAt); timestamp(s.restExpiredAt)
                require(s.restEndsAt == null || s.restExpiredAt == null)
                require(s.templateId == null || s.templateId in ids["workout"].orEmpty())
                require(s.finishedAt == null || s.restEndsAt == null && s.restExpiredAt == null)
                require(s.exercises.size <= 1000); order(s.exercises.map { it.order })
                s.exercises.forEach { e ->
                    register("exerciseSession", e.id); name(e.name); require(e.equipment.length <= 300 && e.rest in 0..86400 && e.sets.size <= 100); note(e.notes)
                    require(e.exerciseId == null || e.exerciseId in catalogue)
                    require(e.templateId == null || e.templateId in ids["template"].orEmpty())
                    order(e.sets.map { it.order })
                    e.sets.forEach { set ->
                        register("setLog", set.id); SetType.valueOf(set.type); val state = SetStatus.valueOf(set.status)
                        val target = set.prescription.model(); target.validate()
                        require(set.weightKg == null || set.weightKg.isFinite() && set.weightKg >= 0)
                        require(set.reps == null || set.reps >= 0); require(set.seconds == null || set.seconds >= 0)
                        timestamp(set.completedAt)
                        require(((set.weightKg ?: 0.0) * (set.reps ?: 0)).isFinite())
                        require(if (target.minDurationSeconds != null) set.weightKg == null && set.reps == null else set.seconds == null)
                        require((state == SetStatus.COMPLETED) == (set.completedAt != null))
                        require(s.finishedAt == null || state == SetStatus.COMPLETED || state == SetStatus.SKIPPED)
                    }
                }
                require(s.exercises.flatMap { it.sets }.filter { it.status == SetStatus.COMPLETED.name }.sumOf { (it.weightKg ?: 0.0) * (it.reps ?: 0) }.isFinite())
            }
        } catch (e: BackupException) { throw e
        } catch (_: Exception) { throw BackupException(BackupIssue.INVALID) }
    }
}
