package br.com.treino.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.RoomDataMaintenance
import br.com.treino.data.repository.RoomSessionRepository
import br.com.treino.data.timer.AlertPlayback
import br.com.treino.data.timer.RestAlertOutput
import br.com.treino.data.timer.TimedExerciseTimer
import br.com.treino.domain.model.AppSettings
import br.com.treino.domain.model.SetStatus
import br.com.treino.domain.model.WorkoutSession
import br.com.treino.domain.repository.RestTimer
import br.com.treino.importexport.BackupFixture
import br.com.treino.ui.TestSettings
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class TimedExerciseTimerTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val clock = object : Clock() {
        var now = BackupFixture.at
        override fun instant() = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(now, zone)
    }
    private val settings = TestSettings()
    private lateinit var database: TreinoDatabase
    private lateinit var sessions: RoomSessionRepository
    private lateinit var sessionId: UUID
    private lateinit var setId: UUID
    private var alerts = 0
    private val output = object : RestAlertOutput {
        override suspend fun play(settings: AppSettings): AlertPlayback {
            alerts++
            return AlertPlayback(false, false, false, false)
        }
    }
    private val rest = object : RestTimer {
        override fun sync(session: WorkoutSession?) = Unit
        override suspend fun expire(sessionId: UUID, deadline: Instant) = Unit
    }
    private fun timer() = TimedExerciseTimer(context, sessions, settings, rest, clock)
    private suspend fun session() = sessions.getSession(sessionId)!!
    private suspend fun timedSet() = session().exercises.last().sets.single()

    @Before fun setUp() = runBlocking {
        database = Room.inMemoryDatabaseBuilder(context, TreinoDatabase::class.java).build()
        sessions = RoomSessionRepository(database, clock, settings)
        val maintenance = RoomDataMaintenance(database, settings, clock)
        val backup = BackupFixture.document()
        val program = backup.programs.single()
        val workout = program.workouts.single()
        val exercises = workout.exercises.map { it.copy(rest = 60) }
        val withRest = backup.copy(programs = listOf(program.copy(workouts = listOf(workout.copy(exercises = exercises)))))
        maintenance.restore(maintenance.preview(withRest))
        sessionId = sessions.startSession(workout.id)
        setId = timedSet().id
    }

    @After fun tearDown() { database.close() }

    @Test fun reachesPrescribedMinimumOnceAndKeepsCountingUntilManualCompletion() = runBlocking {
        val initial = timer()
        assertEquals(600, timedSet().durationSeconds)
        initial.start(sessionId, setId, automaticRest = false)
        val persisted = initial.countdown.value!!
        val restored = timer()
        assertEquals(persisted, restored.countdown.value)
        assertEquals(480, persisted.goalSeconds)
        clock.now = persisted.deadline
        restored.expire(persisted.token, output)
        restored.expire(persisted.token, output)
        assertEquals(1, alerts)
        assertTrue(restored.countdown.value!!.reached)
        assertEquals(SetStatus.PENDING, timedSet().status)
        assertNull(session().restEndsAt)
        clock.now = persisted.deadline.plusSeconds(17)
        restored.finish(sessionId, setId)
        assertEquals(497, timedSet().durationSeconds)
        assertEquals(SetStatus.COMPLETED, timedSet().status)
        assertNull(restored.countdown.value)
    }

    @Test fun autoCompletionRecordsOnceAndStartsConfiguredRest() = runBlocking {
        val timer = timer()
        timer.start(sessionId, setId, automaticRest = true)
        val active = timer.countdown.value!!
        clock.now = active.deadline
        timer.expire(active.token, output)
        clock.now = active.deadline.plusSeconds(6)
        timer.expire(active.token, output)
        assertNull(timer.countdown.value)
        assertEquals(480, timedSet().durationSeconds)
        assertEquals(active.deadline, timedSet().completedAt)
        assertEquals(active.deadline.plusSeconds(60), session().restEndsAt)
        assertEquals(1, alerts)
    }

    @Test fun disabledRestStillAllowsExerciseAlertAndRecording() = runBlocking {
        settings.setRestTimerEnabled(false)
        val timer = timer()
        timer.start(sessionId, setId, automaticRest = true)
        val active = timer.countdown.value!!
        clock.now = active.deadline
        timer.expire(active.token, output)
        assertEquals(SetStatus.COMPLETED, timedSet().status)
        assertNull(session().restEndsAt)
        assertEquals(1, alerts)
    }

    @Test fun stoppedCountdownIgnoresAnAlarmAlreadyInFlight() = runBlocking {
        val timer = timer()
        timer.start(sessionId, setId, automaticRest = true)
        val active = timer.countdown.value!!
        timer.stop(sessionId)
        clock.now = active.deadline
        timer.expire(active.token, output)
        assertEquals(SetStatus.PENDING, timedSet().status)
        assertEquals(0, alerts)
    }

    @Test fun timerReusesTheLastConfigurationAfterRecreation() = runBlocking {
        val initial = timer()
        assertNull(initial.automaticRest.value)
        initial.start(sessionId, setId, automaticRest = true)
        initial.stop(sessionId)
        val restored = timer()
        assertEquals(true, restored.automaticRest.value)
        restored.start(sessionId, setId)
        assertTrue(restored.countdown.value!!.automaticRest)
        restored.stop(sessionId)
        restored.configure(false)
        val updated = timer()
        assertEquals(false, updated.automaticRest.value)
        assertNull(updated.countdown.value)
        updated.start(sessionId, setId)
        assertFalse(updated.countdown.value!!.automaticRest)
    }
}
