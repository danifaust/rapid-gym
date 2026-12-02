package br.com.treino.data

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.TreinoApplication
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.data.timer.*
import br.com.treino.domain.model.AppSettings
import br.com.treino.importexport.BackupFixture
import br.com.treino.ui.TestSettings
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35], application = TreinoApplication::class)
class RestPlaybackServiceTest {
    private val context = ApplicationProvider.getApplicationContext<TreinoApplication>()

    @Test fun staleAlarmDoesNotStartAnotherPlaybackService() {
        val alarm = Intent(AndroidRestTimer.ACTION_REST)
            .putExtra(AndroidRestTimer.EXTRA_SESSION, BackupFixture.id(19).toString())
            .putExtra(AndroidRestTimer.EXTRA_DEADLINE, Instant.EPOCH.toEpochMilli())
        RestAlarmReceiver().onReceive(context, alarm)
        assertNull(Shadows.shadowOf(context).nextStartedService)
    }

    @Test fun countdownStartsInForegroundWithSilentNoticeAndPromotesMediaOnlyForPlayback() {
        val controller = Robolectric.buildService(RestPlaybackService::class.java).create()
        try {
            val service = controller.get()
            val shadow = Shadows.shadowOf(service)
            assertEquals(RestPlaybackService.NOTIFICATION_ID, shadow.lastForegroundNotificationId)
            val channel = context.getSystemService(NotificationManager::class.java).getNotificationChannel(shadow.lastForegroundNotification.channelId)
            assertNull(channel.sound); assertFalse(channel.shouldVibrate())
            if (Build.VERSION.SDK_INT >= 34) assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, service.foregroundServiceType)
        } finally { controller.destroy() }
    }

    @Test fun tenSecondTestUsesADifferentAlarmAndDoesNotChangeTheActiveWorkout() = runBlocking {
        withFixture { sessions, settings, timer, _ ->
            sessions.adjustRest(BackupFixture.id(19), 30)
            val before = sessions.getSession(BackupFixture.id(19))!!
            timer.sync(before)
            timer.testInBackground()
            val alarms = Shadows.shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
            assertEquals(2, alarms.size)
            assertTrue(alarms.any { it.triggerAtMs == BackupFixture.at.plusSeconds(70).toEpochMilli() })
            assertEquals(before, sessions.getSession(before.id))
            // Master disable also removes the separate test, so it cannot ring after being disabled.
            settings.setRestTimerEnabled(false); timer.setEnabled(false)
            assertTrue(Shadows.shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.isEmpty())
        }
    }

    @Test fun serviceExpiryUsesCurrentSettingsAndConsumesTheDeadlineOnlyOnce() = runBlocking {
        withFixture { sessions, settings, timer, output ->
            val command = Intent(RestPlaybackService.ACTION_EXPIRE).putExtra(AndroidRestTimer.EXTRA_SESSION, BackupFixture.id(19).toString())
                .putExtra(AndroidRestTimer.EXTRA_DEADLINE, BackupFixture.at.plusSeconds(60).toEpochMilli())
            settings.setTimerSoundEnabled(false)
            deliverRestPlayback(command, sessions, settings, timer, output)
            deliverRestPlayback(command, sessions, settings, timer, output)
            assertEquals(1, output.calls.size)
            assertFalse(output.calls.single().timerSoundEnabled)
            assertEquals(BackupFixture.at.plusSeconds(60), sessions.getSession(BackupFixture.id(19))!!.restExpiredAt)
        }
    }

    @Test fun backgroundTestIsIndependentAndDisabledTimerSuppressesItsOutput() = runBlocking {
        withFixture { sessions, settings, timer, output ->
            val before = sessions.getSession(BackupFixture.id(19))
            deliverRestPlayback(Intent(RestPlaybackService.ACTION_TEST), sessions, settings, timer, output)
            assertEquals(1, output.calls.size)
            assertEquals(before, sessions.getSession(BackupFixture.id(19)))
            settings.setRestTimerEnabled(false)
            deliverRestPlayback(Intent(RestPlaybackService.ACTION_TEST), sessions, settings, timer, output)
            assertEquals(1, output.calls.size)
        }
    }

    @Test fun acknowledgedPlaybackRejectsSkippedOrSupersededRest() = runBlocking {
        withFixture { sessions, settings, timer, output ->
            sessions.consumeRest(BackupFixture.id(19), BackupFixture.at.plusSeconds(60))
            sessions.skipRest(BackupFixture.id(19))
            deliverRestPlayback(Intent(RestPlaybackService.ACTION_PLAY), sessions, settings, timer, output, Clock.fixed(BackupFixture.at.plusSeconds(60), ZoneOffset.UTC))
            assertTrue(output.calls.isEmpty())
        }
    }

    @Test fun deniedBackgroundServiceStartFallsBackToNotificationWithoutCrashing() = runBlocking {
        if (Build.VERSION.SDK_INT >= 33) Shadows.shadowOf(context).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        context.getSystemService(android.media.AudioManager::class.java).setStreamVolume(android.media.AudioManager.STREAM_ALARM,5,0)
        val blocked = object : android.content.ContextWrapper(context) {
            override fun startForegroundService(intent: Intent): android.content.ComponentName? = throw IllegalStateException("Service start blocked")
        }
        val result = ServiceRestAlert(blocked).play(AppSettings())
        assertFalse(result.failed)
        assertEquals(1, Shadows.shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.size)
        assertTrue(RestAlertStatus.summary(context)!!.contains("bloqueou o serviço"))
    }

    private suspend fun withFixture(block: suspend (RoomSessionRepository, TestSettings, AndroidRestTimer, Output) -> Unit) {
        val db = Room.inMemoryDatabaseBuilder(context, TreinoDatabase::class.java).build()
        try {
            val settings = TestSettings(AppSettings())
            val maintenance = RoomDataMaintenance(db, settings, Clock.fixed(BackupFixture.at, ZoneOffset.UTC))
            maintenance.restore(maintenance.preview(BackupFixture.document(true)))
            val clock = Clock.fixed(BackupFixture.at.plusSeconds(60), ZoneOffset.UTC)
            val sessions = RoomSessionRepository(db, clock, settings)
            val output = Output()
            block(sessions, settings, AndroidRestTimer(context, sessions, settings, clock, output), output)
        } finally { db.close() }
    }
    private class Output : RestAlertOutput {
        val calls = mutableListOf<AppSettings>()
        override suspend fun play(settings: AppSettings): AlertPlayback { calls += settings; return AlertPlayback(true, true, false, false) }
    }
}
