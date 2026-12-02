package br.com.treino.importexport

import br.com.treino.domain.model.*
import br.com.treino.importexport.exporter.ProgramExporter
import br.com.treino.importexport.importer.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class FinalReferenceAbcdTest {
    private val parser=ProgramParser()
    private val program get()=parser.parse(File("../programs/treino-abcd.program.v1.json").readText())
    @Test fun finalProgramUsesTheUsersUniformTargetsAndExplicitStaticDurations() {
        val p=program
        assertEquals(listOf(10,9,10,11),p.workouts.map {it.exercises.size})
        assertEquals(112,p.workouts.sumOf {w->w.exercises.sumOf {it.sets.size}})
        val abs=setOf("Abdominal remador","Abdominal twist sentado","Abdominal supra com pernas elevadas","Elevação de pernas deitado","Abdominal sit-up")
        p.workouts.flatMap {it.exercises}.forEach {e->
            val cardio=e.exercise.equipment in setOf("bike","treadmill")
            assertEquals(if(cardio)1 else 3,e.sets.size)
            assertEquals(if(cardio)0 else 60,e.restSeconds)
            e.sets.forEach {s->
                when {
                    e.exercise.equipment=="bike"->assertEquals(1200,s.prescription.minDurationSeconds)
                    e.exercise.equipment=="treadmill"->assertEquals(1800,s.prescription.minDurationSeconds)
                    s.prescription.minDurationSeconds!=null->assertEquals(30,s.prescription.minDurationSeconds)
                    else->assertEquals(if(e.exercise.name in abs)20 else 10,s.prescription.targetReps)
                }
            }
        }
        assertEquals(15,p.workouts.sumOf {w->w.exercises.sumOf {e->e.sets.count {it.type==SetType.WARMUP}}})
        assertFalse(p.description.contains("Pirâmides"))
    }
    @Test fun finalProgramMatchesAllThirtySevenExercisesIncludingTheExactNewVariantsAndRoundtrips() {
        val seeds=builtInExercises();val imported=program
        val plan=planProgramImport(imported,seeds)
        assertEquals(37,plan.entries.size)
        assertTrue(plan.entries.all {it.match.automatic!=null})
        assertEquals("cable",plan.entries.first {it.exercise.name=="Puxada frente pronada na polia"}.match.automatic!!.equipment)
        assertEquals("Desenvolvimento com halteres sentado",plan.entries.first {it.exercise.name=="Desenvolvimento com halteres sentado"}.match.automatic!!.displayName)
        val result=plan.materialize(plan.defaultChoices)
        assertTrue(result.newExercises.isEmpty())
        assertEquals(imported,parser.parse(ProgramExporter().export(result.program,seeds)))
    }
}
