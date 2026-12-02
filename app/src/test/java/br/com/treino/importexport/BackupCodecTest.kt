package br.com.treino.importexport

import br.com.treino.importexport.backup.*
import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test

class BackupCodecTest {
    @Test fun completeBackupRoundTripsSnapshotsSettingsAliasesAndManualClears() {
        val source = BackupFixture.document(active = true)
        assertEquals(source, BackupCodec.decode(BackupCodec.encode(source)))
        val set = source.sessions.first().exercises.single().sets[1]
        assertTrue(set.repsEdited); assertNull(set.reps)
    }
    @Test fun rejectsProgramFilesUnknownVersionsMissingFieldsAndMalformedUuid() {
        val text = BackupCodec.encode(BackupFixture.document())
        listOf("{\"schema_version\":1,\"type\":\"program\"}", text.replace("\"schema_version\":3", "\"schema_version\":99"),
            text.replace("\"programs\":", "\"unknown\":"), text.replace(BackupFixture.id(3).toString(), "invalid-uuid"), "{broken").forEach { invalid ->
            try { BackupCodec.decode(invalid); fail(invalid.take(80)) } catch (_: BackupException) { }
        }
    }
    @Test fun rejectsDuplicatesDanglingReferencesNegativeValuesAndBrokenCompletionState() {
        val original = BackupFixture.document()
        val e = original.sessions.single().exercises.first()
        val s = e.sets.first()
        val badSets = listOf(s.copy(weightKg = -1.0), s.copy(completedAt = null), s.copy(seconds = 30),
            s.copy(weightKg = Double.MAX_VALUE, reps = Int.MAX_VALUE))
        val changed = badSets.map { bad -> original.copy(sessions = original.sessions.map { it.copy(exercises = listOf(e.copy(sets = listOf(bad))) + it.exercises.drop(1)) }) }
        val variants = changed + original.copy(exercises = original.exercises + original.exercises.first()) + original.copy(exercises = emptyList()) +
            original.copy(createdAt = java.time.Instant.MAX)
        variants.forEach { b -> try { BackupCodec.validate(b); fail() } catch (_: BackupException) { } }
    }
    @Test fun rejectsOversizedDeeplyNestedAndInvalidUtf8Files() {
        try { readBackupText(ByteArrayInputStream(ByteArray(MAX_BACKUP_BYTES + 1))); fail() } catch (e: BackupException) { assertEquals(BackupIssue.TOO_LARGE, e.issue) }
        try { BackupCodec.decode("[".repeat(40) + "]".repeat(40)); fail() } catch (_: BackupException) { }
        try { readBackupText(ByteArrayInputStream(byteArrayOf(0xc3.toByte(), 0x28))); fail() } catch (_: java.nio.charset.CharacterCodingException) { }
    }
}
