package br.com.treino.importexport

import br.com.treino.domain.model.*
import br.com.treino.importexport.importer.*
import br.com.treino.importexport.exporter.ProgramExporter
import br.com.treino.importexport.schema.*
import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ProgramExchangeTest {
    private val parser = ProgramParser()
    private fun file(prescription: String, name: String = "Supino") = """{
        "schema_version":1,"type":"program","program":{"name":"ABC","workouts":[
          {"name":"B","exercises":[{"exercise":{"name":"$name","equipment":"dumbbell"},"prescription":$prescription}]}
        ]}}
    """

    @Test fun parsesCompleteReferenceFixtureAndExpandsCompactSets() {
        val p = parser.parse(File("../fixtures/treino-abc.program.v1.json").readText())
        assertEquals(listOf("Treino A", "Treino B", "Treino C"), p.workouts.map { it.name })
        assertEquals(21, p.workouts.sumOf { it.exercises.size })
        assertEquals(59, p.workouts.sumOf { it.exercises.sumOf { e -> e.sets.size } })
        val exercise = p.workouts.first().exercises.first()
        assertEquals(60, exercise.restSeconds)
        assertEquals(List(3) { SetPrescription(minReps = 6, maxReps = 10) }, exercise.sets.map { it.prescription })
        assertEquals(480, p.workouts.first().exercises.last().sets.single().prescription.minDurationSeconds)
    }

    @Test fun acceptsExplicitWarmupWorkingAndDurationSets() {
        val parsed = parser.parse(file("""{"sets":[{"type":"warmup","reps":10},
            {"type":"working","reps":{"min":6,"max":10}},
            {"type":"working","duration_seconds":{"min":60,"max":90}}],"rest_seconds":60}"""))
        val sets = parsed.workouts.single().exercises.single().sets
        assertEquals(listOf(SetType.WARMUP, SetType.WORKING, SetType.WORKING), sets.map { it.type })
        assertEquals(10, sets.first().prescription.targetReps)
        assertEquals(60, sets.last().prescription.minDurationSeconds)
    }

    @Test fun rejectsInvalidCountsBoundsAmbiguityAndUnknownTypes() {
        listOf(
            """{"sets":0,"reps":10}""", """{"sets":101,"reps":10}""",
            """{"sets":"3","reps":10}""", """{"sets":1.5,"reps":10}""",
            """{"sets":3,"reps":{"min":10,"max":6}}""", """{"sets":3,"reps":0}""",
            """{"sets":3,"reps":10,"rest_seconds":-1}""",
            """{"duration_seconds":{"min":720,"max":480}}""",
            """{"sets":[],"reps":10}""", """{"sets":[{"type":"drop","reps":10}]}""",
            """{"sets":[{"reps":10}],"reps":10}""",
            """{"sets":3,"reps":10,"duration_seconds":{"min":60,"max":90}}""",
            """{"sets":3,"reps":10,"weight_kg":20}"""
        ).forEach { input -> assertThrows(ImportValidationException::class.java) { parser.parse(file(input)) } }
        assertThrows(ImportValidationException::class.java) { parser.parse(file("""{"sets":3,"reps":10}""", " ")) }
    }

    @Test fun keepsBackupAndFutureVersionsSeparateAndRequiresAnExplicitVersion() {
        val input = file("""{"sets":3,"reps":10}""")
        assertEquals(ImportIssue.WRONG_FORMAT, assertThrows(ImportValidationException::class.java) {
            parser.parse(input.replace("\"type\":\"program\"", "\"type\":\"backup\""))
        }.issue)
        assertEquals(ImportIssue.UNSUPPORTED_VERSION, assertThrows(ImportValidationException::class.java) {
            parser.parse(input.replace("\"schema_version\":1", "\"schema_version\":2"))
        }.issue)
        assertThrows(ImportValidationException::class.java) { parser.parse(input.replace("\"schema_version\":1,", "")) }
        assertThrows(ImportValidationException::class.java) { parser.parse("not json") }
    }

    @Test fun exportImportRoundtripPreservesTheWholeReferencePlanWithoutDeviceIds() {
        val imported = parser.parse(File("../fixtures/treino-abc.program.v1.json").readText())
        val plan = planProgramImport(imported, emptyList())
        val materialized = plan.materialize(plan.defaultChoices)
        assertEquals(20, materialized.newExercises.size)
        val exported = ProgramExporter().export(materialized.program, materialized.newExercises)
        assertEquals(imported, parser.parse(exported))
        assertFalse(exported.contains("\"id\""))
        assertFalse(exported.contains("weight"))
        assertFalse(exported.contains("sessions"))
    }

    @Test fun explicitSetsNotesAndAliasesRoundtrip() {
        val input = file("""{"sets":[{"type":"warmup","reps":10},{"type":"working","reps":{"min":6,"max":10,"target":8}}],"rest_seconds":75}""")
            .replace("\"equipment\":\"dumbbell\"", "\"equipment\":\"dumbbell\",\"aliases\":[\"Bench\"],\"notes\":\"Catalog note\"")
            .replace("\"prescription\":", "\"notes\":\"Template note\",\"prescription\":")
        val parsed = parser.parse(input)
        val plan = planProgramImport(parsed, emptyList())
        val result = plan.materialize(plan.defaultChoices)
        assertEquals(parsed, parser.parse(ProgramExporter().export(result.program, result.newExercises)))
    }

    @Test fun optionalForeignIdsDoNotBecomeDeviceIdentity() {
        val input = file("""{"sets":3,"reps":10}""").replace("\"name\":\"Supino\"", "\"id\":\"foreign-id\",\"name\":\"Supino\"")
        val plan = planProgramImport(parser.parse(input), emptyList())
        assertEquals(1, plan.materialize(plan.defaultChoices).newExercises.size)
    }

    @Test fun boundedFileReaderAcceptsUtf8AndRejectsOversizeOrInvalidBytes() {
        assertEquals("Máquina", readBoundedProgram(ByteArrayInputStream("Máquina".toByteArray())))
        assertThrows(ImportValidationException::class.java) { readBoundedProgram(ByteArrayInputStream(ByteArray(MAX_PROGRAM_BYTES + 1))) }
        assertThrows(java.nio.charset.CharacterCodingException::class.java) { readBoundedProgram(ByteArrayInputStream(byteArrayOf(0xC3.toByte(), 0x28))) }
    }
}
