package br.com.treino.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.data.timer.*
import br.com.treino.domain.model.*
import br.com.treino.importexport.BackupFixture
import br.com.treino.ui.TestSettings
import java.time.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class RestAlertDeliveryTest {
    private lateinit var db: TreinoDatabase
    private lateinit var sessions: RoomSessionRepository
    private val settings = TestSettings(AppSettings(true, true))
    private val clock = TestClock()
    private lateinit var scope: CoroutineScope
    private lateinit var context: Context
    @Before fun setup() = runBlocking<Unit> {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TreinoDatabase::class.java).build()
        val maintenance = RoomDataMaintenance(db, settings, clock)
        maintenance.restore(maintenance.preview(BackupFixture.document(true)))
        sessions = RoomSessionRepository(db, clock)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    }
    @After fun close() { scope.cancel(); db.close() }
    @Test fun lateReturnAcknowledgesRestWithoutRingingAgain() = runBlocking {
        val calls = mutableListOf<AppSettings>()
        val output = object : RestAlertOutput { override suspend fun play(settings: AppSettings): AlertPlayback {
            calls += settings; return AlertPlayback(settings.vibrationEnabled, settings.timerSoundEnabled, false, false)
        } }
        val timer = AndroidRestTimer(context, sessions, settings, clock, output, scope)
        val deadline = sessions.getSession(BackupFixture.id(19))!!.restEndsAt!!
        clock.current = deadline.plusSeconds(45)
        timer.expire(BackupFixture.id(19), deadline)
        timer.expire(BackupFixture.id(19), deadline)
        assertTrue(calls.isEmpty())
        assertEquals(deadline, sessions.getSession(BackupFixture.id(19))!!.restExpiredAt)
        assertNull(sessions.getSession(BackupFixture.id(19))!!.restEndsAt)
    }
    @Test fun leavingTheCallerDoesNotCancelAnAcknowledgedAlert() = runBlocking {
        val started = CompletableDeferred<Unit>(); val finish = CompletableDeferred<Unit>(); val delivered = CompletableDeferred<Unit>()
        val output = object : RestAlertOutput { override suspend fun play(settings: AppSettings): AlertPlayback {
            started.complete(Unit); finish.await(); delivered.complete(Unit); return AlertPlayback(true, true, false, false)
        } }
        val timer = AndroidRestTimer(context, sessions, settings, clock, output, scope)
        val deadline = sessions.getSession(BackupFixture.id(19))!!.restEndsAt!!
        clock.current = deadline
        val caller = launch { timer.expire(BackupFixture.id(19), deadline) }
        started.await(); caller.cancelAndJoin(); finish.complete(Unit)
        withTimeout(2000) { delivered.await() }
        assertNull(sessions.getSession(BackupFixture.id(19))!!.restEndsAt)
    }
    @Test fun previewDoesNotAcknowledgeOrAlterTheWorkoutTimer() = runBlocking {
        var calls = 0
        val output = object : RestAlertOutput { override suspend fun play(settings: AppSettings): AlertPlayback { calls++; return AlertPlayback(true, true, false, false) } }
        val timer = AndroidRestTimer(context, sessions, settings, clock, output, scope)
        val before = sessions.getSession(BackupFixture.id(19))
        timer.preview()
        assertEquals(1, calls); assertEquals(before, sessions.getSession(BackupFixture.id(19)))
    }
    @Test fun veryOldOrSkippedDeadlinesNeverPlay() = runBlocking {
        var calls = 0
        val output = object : RestAlertOutput { override suspend fun play(settings: AppSettings): AlertPlayback { calls++; return AlertPlayback(true, true, false, false) } }
        val timer = AndroidRestTimer(context, sessions, settings, clock, output, scope)
        val deadline = sessions.getSession(BackupFixture.id(19))!!.restEndsAt!!
        clock.current = deadline.plusSeconds(121)
        timer.expire(BackupFixture.id(19), deadline)
        assertEquals(0, calls)
        assertNull(sessions.getSession(BackupFixture.id(19))!!.restEndsAt)
    }
    @Test fun discardingDuringPendingDeliveryPreventsTheAlertFromStarting() = runBlocking {
        val waiting = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val blockedSettings = object : br.com.treino.domain.repository.SettingsRepository by settings {
            override val settings = kotlinx.coroutines.flow.flow {
                waiting.complete(Unit); release.await(); emit(AppSettings(true, true))
            }
        }
        var calls = 0
        val output = object : RestAlertOutput { override suspend fun play(settings: AppSettings): AlertPlayback { calls++; return AlertPlayback(true, true, false, false) } }
        val timer = AndroidRestTimer(context, sessions, blockedSettings, clock, output, scope)
        val deadline = sessions.getSession(BackupFixture.id(19))!!.restEndsAt!!
        clock.current = deadline
        val delivery = launch { timer.expire(BackupFixture.id(19), deadline) }
        waiting.await(); sessions.discardSession(BackupFixture.id(19)); release.complete(Unit)
        delivery.join(); assertEquals(0, calls)
    }
    private class TestClock(var current: Instant = BackupFixture.at) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(current, zone)
        override fun instant(): Instant = current
    }
}
