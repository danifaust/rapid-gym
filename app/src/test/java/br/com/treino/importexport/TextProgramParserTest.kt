package br.com.treino.importexport

import br.com.treino.importexport.importer.TextProgramParser
import br.com.treino.importexport.schema.*
import org.junit.Assert.*
import org.junit.Test

class TextProgramParserTest {
    private val parser = TextProgramParser()
    @Test fun parsesTheOriginalMultilineExampleWithoutRewritingExerciseNames() {
        val p = parser.parse("""Treino B
            |Supino 30° Bilateral - Halter
            |3x6-10
            |60s
            |Supino Reto Vertical - Máquina
            |3x6-10
            |60s
            |Esteira
            |8-12 min""".trimMargin())
        assertEquals(listOf("Supino 30° Bilateral", "Supino Reto Vertical", "Esteira"), p.workouts.single().exercises.map { it.exercise.name })
        assertEquals(listOf("dumbbell", "machine", ""), p.workouts.single().exercises.map { it.exercise.equipment })
        assertEquals(3, p.workouts.single().exercises.first().sets.size)
        assertEquals(480, p.workouts.single().exercises.last().sets.single().prescription.minDurationSeconds)
        assertEquals(720, p.workouts.single().exercises.last().sets.single().prescription.maxDurationSeconds)
    }
    @Test fun compactRestSuffixIsNotMistakenForADurationExercise() {
        val p = parser.parse("Treino B\nSupino inclinado halter 3x6-10 60s\nSupino máquina 3x6-10 60s\nEsteira 10min")
        val sets = p.workouts.single().exercises.first().sets
        assertEquals(3, sets.size); assertEquals(6, sets.first().prescription.minReps)
        assertEquals("Supino inclinado halter", p.workouts.single().exercises.first().exercise.name)
        assertEquals(60, p.workouts.single().exercises.first().restSeconds)
        assertEquals(600, p.workouts.single().exercises.last().sets.single().prescription.minDurationSeconds)
    }
    @Test fun supportsProgramTitlesMultipleWorkoutsTargetsAndNumberedNames() {
        val p = parser.parse("Programa: Minha ficha\nTreino A\n1. Rosca 3×10 45s\nTreino B\nPrancha 30s")
        assertEquals("Minha ficha", p.name); assertEquals(2, p.workouts.size)
        assertEquals(10, p.workouts.first().exercises.single().sets.first().prescription.targetReps)
        assertEquals(30, p.workouts.last().exercises.single().sets.single().prescription.maxDurationSeconds)
    }
    @Test fun rejectsMissingRestReversedRangesAndUnrecognizedLinesInsteadOfGuessing() {
        listOf("Treino A\nSupino 3x6-10", "Treino A\nSupino 3x10-6 60s", "Treino A\nSupino três séries", "Treino A\nRosca 0x10 60s", "Treino A").forEach { text ->
            try { parser.parse(text); fail(text) } catch (e: ImportValidationException) { assertEquals(ImportIssue.INVALID_CONTENT, e.issue); assertTrue(e.location.startsWith("linha ")) }
        }
    }
}
