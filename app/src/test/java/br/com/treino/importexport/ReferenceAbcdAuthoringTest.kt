package br.com.treino.importexport

import br.com.treino.domain.model.*
import br.com.treino.importexport.exporter.ProgramExporter
import br.com.treino.importexport.importer.*
import org.junit.Assert.*
import org.junit.Test

/** Synthetic values exercise the authoring format; they are never shipped as a user program. */
class ReferenceAbcdAuthoringTest {
    private val parser=ProgramParser()
    private val program get()=parser.parse(javaClass.getResourceAsStream("/abcd-authoring-synthetic.json")!!.bufferedReader(Charsets.UTF_8).use {it.readText()})

    @Test fun allFortyEntriesKeepPyramidsWarmupsAndDurationGoalsSeparate() {
        val p=program
        assertEquals(listOf("Treino A","Treino B","Treino C","Treino D"),p.workouts.map {it.name})
        assertEquals(listOf(10,9,10,11),p.workouts.map {it.exercises.size})
        assertEquals(118,p.workouts.sumOf {w->w.exercises.sumOf {it.sets.size}})
        assertEquals(listOf(12,10,10,8),p.workouts[0].exercises.first().sets.map {it.prescription.targetReps})
        assertEquals(listOf(12,10,10,8),p.workouts[3].exercises[1].sets.map {it.prescription.targetReps})
        assertEquals(12,p.workouts.sumOf {w->w.exercises.sumOf {e->e.sets.count {it.type==SetType.WARMUP}}})
        assertEquals(17,p.workouts[2].exercises[1].sets.first().prescription.minDurationSeconds)
        assertEquals(19,p.workouts[2].exercises[2].sets.first().prescription.minDurationSeconds)
        assertEquals(123,p.workouts[1].exercises.last().sets.single().prescription.minDurationSeconds)
        assertEquals(321,p.workouts[3].exercises[8].sets.single().prescription.minDurationSeconds)
        assertEquals(2,p.workouts.flatMap {it.exercises}.count {it.notes.contains("drop",ignoreCase=true)})
    }

    @Test fun explicitCoreAndCardioRestsDoNotGetReplacedByTheGeneralRest() {
        val p=program
        assertEquals(77,p.workouts[0].exercises.first().restSeconds)
        assertEquals(List(3) {60},p.workouts[0].exercises.subList(6,9).map {it.restSeconds})
        assertEquals(15,p.workouts[1].exercises[7].restSeconds)
        assertEquals(0,p.workouts[1].exercises.last().restSeconds)
        listOf(0,2).forEach {assertEquals(1200,p.workouts[it].exercises.last().sets.single().prescription.minDurationSeconds)}
    }

    @Test fun differentApparatusAndPosturesStayNewInsteadOfAutoMatchingAnotherGuide() {
        val seeds=builtInExercises().take(101)
        val plan=planProgramImport(program,seeds)
        val unmatched=plan.entries.filter {it.match.automatic==null}.map {it.exercise.name}.toSet()
        assertEquals(setOf("Puxada frente pronada na polia","Desenvolvimento com halteres sentado"),unmatched)
        val materialized=plan.materialize(plan.defaultChoices)
        assertEquals(unmatched,materialized.newExercises.map {it.displayName}.toSet())
        assertEquals(program,parser.parse(ProgramExporter().export(materialized.program,seeds+materialized.newExercises)))
    }
}
