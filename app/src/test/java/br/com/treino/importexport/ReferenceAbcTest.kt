package br.com.treino.importexport

import br.com.treino.importexport.importer.ProgramParser
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ReferenceAbcTest {
    @Test fun bundledAbcExactlyMatchesTheOriginalUserReference() {
        val p = ProgramParser().parse(File("../fixtures/treino-abc.program.v1.json").readText())
        assertEquals("Treino ABC", p.name)
        val expected = listOf(
            listOf("Pulley Frente Neutra Aberta", "Pulldown Máquina", "Remada Baixa Neutra", "Crucifixo Inverso", "Rosca Scott", "Rosca Martelo", "Esteira"),
            listOf("Supino 30° Bilateral", "Supino Reto Vertical", "Crucifixo no Voador", "Elevação Lateral", "Desenvolvimento Neutro", "Tríceps Pulley", "Tríceps Máquina", "Esteira"),
            listOf("Leg Press Horizontal", "Banco Extensor", "Banco Adutor", "Banco Flexor", "Banco Abdutor", "Panturrilha na Máquina ou Leg Press"))
        assertEquals(listOf("Treino A", "Treino B", "Treino C"), p.workouts.map { it.name })
        assertEquals(expected, p.workouts.map { it.exercises.map { e -> e.exercise.name } })
        val equipment = listOf(listOf("machine", "machine", "machine", "machine", "machine", "dumbbell", "treadmill"),
            listOf("dumbbell", "machine", "machine", "dumbbell", "machine", "cable", "machine", "treadmill"), List(6) { "machine" })
        assertEquals(equipment, p.workouts.map { it.exercises.map { e -> e.exercise.equipment } })
        p.workouts.flatMap { it.exercises }.forEach { e ->
            if (e.exercise.name == "Esteira") {
                val goal = e.sets.single().prescription
                assertEquals(480, goal.minDurationSeconds); assertEquals(720, goal.maxDurationSeconds)
                assertEquals(0, e.restSeconds)
            } else {
                assertEquals(3, e.sets.size); assertEquals(60, e.restSeconds)
                e.sets.forEach { assertEquals(6, it.prescription.minReps); assertEquals(10, it.prescription.maxReps); assertNull(it.prescription.targetReps) }
            }
        }
    }
}
