package br.com.treino.domain

import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.*
import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class ExerciseProgressTest {
    private val at=Instant.parse("2026-11-20T12:00:00Z")
    private val exercise=UUID.randomUUID()
    private fun set(weight:Double?=10.0,reps:Int?=10,seconds:Int?=null,index:Int=0,type:SetType=SetType.WORKING,status:SetStatus=SetStatus.COMPLETED)=SetLog(UUID.randomUUID(),UUID.randomUUID(),index,type,
        if(seconds==null) SetPrescription(targetReps=10) else SetPrescription(minDurationSeconds=30,maxDurationSeconds=30),weight,reps,seconds,status,at.plusSeconds(index.toLong()))
    private fun session(sets:List<SetLog>,date:Instant=at,finished:Boolean=true):WorkoutSession {
        val sid=UUID.randomUUID();val eid=UUID.randomUUID()
        return WorkoutSession(sid,null,"A",date,if(finished)date.plusSeconds(3600) else null,"",null,
            listOf(ExerciseSession(eid,sid,exercise,null,"Rosca","dumbbell",0,"",60,sets.map { it.copy(exerciseSessionId=eid) })))
    }
    @Test fun graphsUseOnlyFinishedWorkingResultsAndMergeRepeatedBlocks() {
        val saved=session(listOf(set(),set(50.0,type=SetType.WARMUP),set(90.0,status=SetStatus.SKIPPED)))
        val duplicate=saved.exercises.single().copy(id=UUID.randomUUID(),orderIndex=1,sets=listOf(set(11.0,8,index=1)))
        val points=exerciseProgress(listOf(saved.copy(exercises=saved.exercises+duplicate),session(listOf(set(100.0)),finished=false)),exercise)
        assertEquals(1,points.size);assertEquals(11.0,points.single().maxWeightKg!!,0.0)
        assertEquals(188.0,points.single().volumeKg!!,0.0);assertEquals(10,points.single().maxReps)
        assertTrue(progressInPeriod(points,30,at.plusSeconds(31L*86400)).isEmpty())
        assertEquals(points,progressInPeriod(points,null,at.plusSeconds(31L*86400)))
    }
    @Test fun todayTenToElevenShowsIncreaseWithoutClaimingRecordWhenHistoryHasTwenty() {
        val old=session(listOf(set(20.0)),at.minusSeconds(86400))
        val active=session(listOf(set(10.0),set(11.0,index=1)),finished=false)
        val result=ExerciseRecordBaseline.from(listOf(old),at).achievements(active)
        val a=result.getValue(active.exercises.single().sets.last().id)
        assertFalse(a.loadRecord);assertEquals(1.0,a.weightDeltaKg!!,0.0)
    }
    @Test fun firstEverSetEstablishesBaselineThenLoadAndRepetitionImprovementsEarnRecords() {
        val active=session(listOf(set(),set(11.0,index=1),set(11.0,12,index=2)),finished=false)
        val result=ExerciseRecordBaseline.from(emptyList(),at).achievements(active)
        val sets=active.exercises.single().sets
        assertFalse(result.getValue(sets[0].id).loadRecord)
        assertTrue(result.getValue(sets[1].id).loadRecord)
        assertTrue(result.getValue(sets[2].id).repsRecord)
        assertFalse(result.getValue(sets[2].id).loadRecord)
    }
    @Test fun pastBaselineAndCorrectionsAreRespectedAndWarmupsNeverWin() {
        val old=session(listOf(set(5.0)),at.minusSeconds(86400))
        val active=session(listOf(set(50.0,type=SetType.WARMUP),set(10.0,index=1)),finished=false)
        val baseline=ExerciseRecordBaseline.from(listOf(old),at)
        val last=active.exercises.single().sets.last()
        assertTrue(baseline.achievements(active).getValue(last.id).loadRecord)
        assertEquals(1,baseline.achievements(active).size)
        val corrected=active.copy(exercises=active.exercises.map { e->e.copy(sets=e.sets.map { if(it.id==last.id)it.copy(weightKg=4.0) else it }) })
        assertFalse(baseline.achievements(corrected).getValue(last.id).loadRecord)
        val undone=active.copy(exercises=active.exercises.map { e->e.copy(sets=e.sets.map { it.copy(status=SetStatus.PENDING) }) })
        assertTrue(baseline.achievements(undone).isEmpty())
    }
    @Test fun bodyweightAndTimedExercisesHaveRelevantRecordsWithoutInventingLoad() {
        val active=session(listOf(set(null,10),set(null,11,index=1),set(null,null,30,index=2),set(null,null,45,index=3)),finished=false)
        val result=ExerciseRecordBaseline.from(emptyList(),at).achievements(active)
        val sets=active.exercises.single().sets
        assertTrue(result.values.none { it.loadRecord });assertTrue(result.getValue(sets[1].id).repsRecord)
        assertTrue(result.getValue(sets[3].id).durationRecord)
        val p=exerciseProgress(listOf(active.copy(finishedAt=at.plusSeconds(60))),exercise).single()
        assertNull(p.maxWeightKg);assertNull(p.volumeKg);assertEquals(45,p.maxDurationSeconds)
    }
}
