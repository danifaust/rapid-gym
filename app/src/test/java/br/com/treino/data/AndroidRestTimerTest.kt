package br.com.treino.data

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.data.timer.AndroidRestTimer
import br.com.treino.domain.model.*
import br.com.treino.importexport.importer.*
import br.com.treino.ui.TestSettings
import java.time.*
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class AndroidRestTimerTest {
    private lateinit var context: Context
    private lateinit var db: TreinoDatabase
    private lateinit var sessions: RoomSessionRepository
    private lateinit var timer: AndroidRestTimer
    private lateinit var id: UUID
    private lateinit var setId: UUID
    private val clock = MutableClock(Instant.parse("2026-11-11T00:00:00Z"))

    @Before fun setup() = runBlocking<Unit> {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TreinoDatabase::class.java).build()
        sessions = RoomSessionRepository(db, clock)
        timer = AndroidRestTimer(context, sessions, TestSettings(), clock)
        val plan = planProgramImport(ProgramParser().parse("""{"schema_version":1,"type":"program","program":{"name":"P","workouts":[
            {"name":"A","exercises":[{"exercise":{"name":"Supino"},"prescription":{"sets":1,"reps":10,"rest_seconds":60}}]}]}}"""), emptyList())
        val imported = plan.materialize(plan.defaultChoices, clock.instant())
        RoomProgramRepository(db).importProgram(imported.program, imported.newExercises, emptyList())
        id = sessions.startSession(imported.program.workouts.single().id)
        setId = sessions.getSession(id)!!.exercises.single().sets.single().id
        sessions.completeSet(setId)
    }
    @After fun close() { db.close() }

    @Test fun schedulesReplacesAndCancelsThePersistedDeadline() = runBlocking {
        val alarms = Shadows.shadowOf(context.getSystemService(AlarmManager::class.java))
        timer.sync(sessions.getSession(id))
        assertEquals(clock.instant().plusSeconds(60).toEpochMilli(), alarms.scheduledAlarms.single().triggerAtTime)
        sessions.adjustRest(id, 30)
        timer.sync(sessions.getSession(id))
        assertEquals(1, alarms.scheduledAlarms.size)
        assertEquals(clock.instant().plusSeconds(90).toEpochMilli(), alarms.scheduledAlarms.single().triggerAtTime)
        sessions.skipRest(id)
        timer.sync(sessions.getSession(id))
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }
    @Test fun staleOrRepeatedAlarmsCannotClearAReplacementTimer() = runBlocking {
        val original = sessions.getSession(id)!!.restEndsAt!!
        sessions.adjustRest(id, 30)
        clock.current = original
        timer.expire(id, original)
        assertEquals(original.plusSeconds(30), sessions.getSession(id)!!.restEndsAt)
        clock.current = original.plusSeconds(30)
        timer.expire(id, original.plusSeconds(30))
        timer.expire(id, original.plusSeconds(30))
        assertNull(sessions.getSession(id)!!.restEndsAt)
        assertEquals(SetStatus.COMPLETED, sessions.getSession(id)!!.exercises.single().sets.single().status)
    }
    @Test fun nativeDeliveryAcceptsModerateSystemDelayOnceButReturningLateDoesNotRing() = runBlocking {
        val output=object:br.com.treino.data.timer.RestAlertOutput {
            var calls=0
            override suspend fun play(settings:AppSettings):br.com.treino.data.timer.AlertPlayback {
                calls++;return br.com.treino.data.timer.AlertPlayback(false,false,false,false)
            }
        }
        val deadline=sessions.getSession(id)!!.restEndsAt!!
        clock.current=deadline.plusSeconds(20)
        timer.expireWith(id,deadline,output,maxDelaySeconds=120)
        timer.expireWith(id,deadline,output,maxDelaySeconds=120)
        assertEquals(1,output.calls)
        sessions.uncompleteSet(setId)
        sessions.completeSet(setId)
        val next=sessions.getSession(id)!!.restEndsAt!!
        clock.current=next.plusSeconds(20)
        timer.expireWith(id,next,output)
        assertEquals(1,output.calls)
        assertNull(sessions.getSession(id)!!.restEndsAt)
    }
    private class MutableClock(var current: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(current, zone)
        override fun instant(): Instant = current
    }
}
