package br.com.treino.data

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.RoomDataMaintenance
import br.com.treino.data.repository.RoomSessionRepository
import br.com.treino.data.timer.TimedExerciseTimer
import br.com.treino.data.timer.WorkoutIdleMonitor
import br.com.treino.data.timer.AlertPlayback
import br.com.treino.data.timer.RestAlertOutput
import br.com.treino.domain.model.AppSettings
import br.com.treino.domain.model.SetStatus
import br.com.treino.domain.model.WorkoutSession
import br.com.treino.domain.repository.RestTimer
import br.com.treino.domain.usecase.WorkoutCommandQueue
import br.com.treino.importexport.BackupFixture
import br.com.treino.ui.TestSettings
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class WorkoutIdleMonitorTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val clock = object : Clock() {
        var now = BackupFixture.at
        override fun instant() = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(now, zone)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var database: TreinoDatabase
    private lateinit var sessions: RoomSessionRepository
    private lateinit var exerciseTimer: TimedExerciseTimer
    private lateinit var monitor: WorkoutIdleMonitor
    private lateinit var id: UUID
    private var saved = 0

    @Before fun setUp() = runBlocking {
        database = Room.inMemoryDatabaseBuilder(context, TreinoDatabase::class.java).build()
        val settings = TestSettings()
        val maintenance = RoomDataMaintenance(database, settings, clock)
        val backup = BackupFixture.document()
        val program = backup.programs.single()
        val workout = program.workouts.single()
        val exercises = workout.exercises.map { exercise ->
            exercise.copy(sets = exercise.sets.map { set ->
                if (set.prescription.minSeconds == null) set
                else set.copy(prescription = set.prescription.copy(minSeconds = 2400, maxSeconds = 2400))
            })
        }
        maintenance.restore(maintenance.preview(backup.copy(
            programs = listOf(program.copy(workouts = listOf(workout.copy(exercises = exercises)))))))
        sessions = RoomSessionRepository(database, clock, settings)
        val rest = object : RestTimer {
            override fun sync(session: WorkoutSession?) = Unit
            override suspend fun expire(sessionId: UUID, deadline: Instant) = Unit
        }
        exerciseTimer = TimedExerciseTimer(context, sessions, settings, rest, clock)
        monitor = WorkoutIdleMonitor(context, sessions, exerciseTimer, rest, WorkoutCommandQueue(scope), { saved++ }, clock)
        id = sessions.startSession(workout.id)
        monitor.onAlarm()
    }

    @After fun tearDown() = runBlocking {
        scope.coroutineContext.job.cancelAndJoin()
        database.close()
    }

    @Test fun warnsAtFifteenAndContinuedWorkoutClosesAtLastLoggedSet() = runBlocking {
        val first = sessions.getSession(id)!!.exercises.first().sets.first()
        val lastCompletedAt = BackupFixture.at.plusSeconds(20)
        clock.now = lastCompletedAt
        sessions.updateSet(first.id, 10.0, 12, null)
        sessions.completeSet(first.id)
        clock.now = lastCompletedAt.plusSeconds(899)
        monitor.onAlarm()
        assertNull(monitor.warning.value)

        clock.now = lastCompletedAt.plusSeconds(900)
        monitor.onAlarm()
        assertEquals(id, monitor.warning.value)
        monitor.interactionFor(id)
        assertNull(monitor.warning.value)
        clock.now = lastCompletedAt.plusSeconds(1800)
        monitor.onAlarm()
        assertNull(sessions.getSession(id)!!.finishedAt)

        clock.now = lastCompletedAt.plusSeconds(2700)
        monitor.onAlarm()
        monitor.onAlarm()
        val finished = sessions.getSession(id)!!
        assertEquals(lastCompletedAt, finished.finishedAt)
        assertNull(finished.restEndsAt)
        assertEquals(listOf(SetStatus.COMPLETED, SetStatus.SKIPPED, SetStatus.SKIPPED, SetStatus.SKIPPED),
            finished.exercises.flatMap { it.sets }.map { it.status })
        assertEquals(1, saved)
    }

    @Test fun timedWorkoutOnlyNotifiesAtTwoHoursEvenAfterAutomaticSetCompletion() = runBlocking {
        val setId = sessions.getSession(id)!!.exercises.last().sets.single().id
        exerciseTimer.start(id, setId, automaticRest = true)
        val stopwatch = exerciseTimer.countdown.value!!
        clock.now = BackupFixture.at.plusSeconds(1800)
        monitor.onAlarm()
        assertNull(monitor.warning.value)
        assertNull(sessions.getSession(id)!!.finishedAt)

        clock.now = stopwatch.deadline
        exerciseTimer.expire(stopwatch.token, object : RestAlertOutput {
            override suspend fun play(settings: AppSettings) = AlertPlayback(false, false, false, false)
        })
        assertNull(exerciseTimer.countdown.value)
        clock.now = BackupFixture.at.plusSeconds(7199)
        monitor.onAlarm()
        val notifications = Shadows.shadowOf(context.getSystemService(NotificationManager::class.java))
        assertNull(monitor.warning.value)
        assertNull(sessions.getSession(id)!!.finishedAt)
        assertTrue(notifications.allNotifications.isEmpty())

        clock.now = BackupFixture.at.plusSeconds(7200)
        monitor.onAlarm()
        monitor.onAlarm()
        assertEquals(stopwatch.deadline, sessions.getSession(id)!!.finishedAt)
        assertEquals(context.getString(br.com.treino.R.string.workout_idle_closed_title),
            notifications.allNotifications.single().extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(1, saved)
    }

    @Test fun newInteractionAfterStoppingTheTimerRestartsTheNormalIdleWindow() = runBlocking {
        val setId = sessions.getSession(id)!!.exercises.last().sets.single().id
        exerciseTimer.start(id, setId, automaticRest = false)
        clock.now = BackupFixture.at.plusSeconds(1200)
        monitor.onAlarm()
        assertNull(monitor.warning.value)
        exerciseTimer.stop(id)
        monitor.interactionFor(id)
        clock.now = BackupFixture.at.plusSeconds(2100)
        monitor.onAlarm()
        assertEquals(id, monitor.warning.value)
        clock.now = BackupFixture.at.plusSeconds(3000)
        monitor.onAlarm()
        assertEquals(BackupFixture.at, sessions.getSession(id)!!.finishedAt)
        assertEquals(1, saved)
    }
}
