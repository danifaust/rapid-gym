package br.com.treino.data

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.timer.*
import br.com.treino.domain.model.AppSettings
import java.time.Instant
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowPowerManager

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35], application = Application::class)
class RestCountdownServiceTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val scheduler = TestCoroutineScheduler()
    @Before fun setup() {
        Dispatchers.setMain(StandardTestDispatcher(scheduler))
        RestAlertVisibility.resumed = false // Another application owns the visible activity.
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        context.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, 7, 0)
        if (Build.VERSION.SDK_INT >= 33) Shadows.shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }
    @After fun close() { Dispatchers.resetMain(); RestAlertVisibility.resumed = false }

    @Test fun explicitTimerTextRoundsUpAndNeverGoesNegative() {
        val start=Instant.parse("2026-11-20T12:00:00Z")
        assertEquals("1:30",restNotificationTime(start.plusSeconds(90),start))
        assertEquals("0:01",restNotificationTime(start.plusMillis(1),start))
        assertEquals("0:00",restNotificationTime(start.minusSeconds(1),start))
    }
    @Test fun countdownDeliversWhileAnotherAppIsVisibleWithoutWaitingForAnAlarmAndKeepsAudioAliveAfterAcknowledgement() {
        val controller = Robolectric.buildService(RestPlaybackService::class.java).create()
        try {
            val service = controller.get()
            val finishAudio = CompletableDeferred<Unit>()
            var plays = 0
            service.commandHandler = { command, output ->
                assertEquals(RestPlaybackService.ACTION_EXPIRE, command.action)
                output.play(AppSettings())
            }
            service.alertOutput = object : RestAlertOutput {
                override suspend fun play(settings: AppSettings): AlertPlayback {
                    if (Build.VERSION.SDK_INT >= 34) assertTrue(service.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE != 0)
                    if (Build.VERSION.SDK_INT >= 29) assertTrue(service.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK != 0)
                    RestNotifications(context).play(settings)
                    plays++
                    finishAudio.await()
                    return AlertPlayback(true, true, false, false)
                }
            }
            service.onStartCommand(countdown(5_000), 0, 1)
            scheduler.runCurrent()
            assertEquals(0, plays)
            val running = Shadows.shadowOf(service).lastForegroundNotification
            assertTrue(running.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
            assertTrue(running.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
            assertTrue(ShadowPowerManager.getLatestWakeLock().isHeld)
            assertTrue(running.extras.getCharSequence(Notification.EXTRA_TEXT).toString().matches(Regex("[0-9]+:[0-9]{2}")))
            assertFalse(running.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("app"))
            scheduler.advanceTimeBy(1000);scheduler.runCurrent()
            assertNotSame(running,Shadows.shadowOf(service).lastForegroundNotification)
            // No Activity resume and no AlarmManager broadcast occur in this test.
            scheduler.advanceTimeBy(6_000); scheduler.runCurrent()
            assertEquals(1, plays)
            val banner = Shadows.shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.single { it.category == Notification.CATEGORY_ALARM }
            val channel = context.getSystemService(NotificationManager::class.java).getNotificationChannel(banner.channelId)
            assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
            assertNotNull(channel.sound); assertTrue(channel.shouldVibrate())
            assertEquals(android.media.AudioAttributes.USAGE_ALARM, channel.audioAttributes.usage)
            assertNotNull(banner.contentIntent); assertEquals(1, banner.actions.size)
            // consumeRest causes sync(null) while the chime is still playing: it must survive.
            service.onStartCommand(Intent(RestPlaybackService.ACTION_CANCEL_REST), 0, 2)
            scheduler.runCurrent()
            assertFalse(Shadows.shadowOf(service).isStoppedBySelf)
            finishAudio.complete(Unit); scheduler.runCurrent()
            assertTrue(Shadows.shadowOf(service).isStoppedBySelf)
            assertTrue(Shadows.shadowOf(service).isForegroundStopped)
            assertFalse(ShadowPowerManager.getLatestWakeLock().isHeld)
        } finally { controller.destroy(); scheduler.runCurrent() }
    }

    @Test fun backgroundServicePlaysTheChimeOnceAndOnlyTheFallbackUsesChannelSound() = runBlocking {
        val manager = context.getSystemService(NotificationManager::class.java)
        val settings = AppSettings()
        val id = java.util.UUID.randomUUID()
        val notifications = RestNotifications(context, id)
        var directCalls = 0
        var directSucceeds = true
        val audio = object : RestAlertOutput {
            override suspend fun play(settings: AppSettings): AlertPlayback {
                directCalls++
                assertTrue(settings.timerSoundEnabled)
                assertFalse(settings.vibrationEnabled)
                return AlertPlayback(false, directSucceeds, false, !directSucceeds)
            }
        }
        val output = ServiceCompletionAlert(context, audio, notifications)
        assertTrue(output.play(settings).sounded)
        val banner = Shadows.shadowOf(manager).allNotifications.single()
        val channel = manager.getNotificationChannel(banner.channelId)
        assertNull(channel.sound)
        assertTrue(channel.shouldVibrate())
        assertEquals(id, WorkoutNotificationIntent.request(Shadows.shadowOf(banner.contentIntent).savedIntent)?.sessionId)
        directSucceeds = false
        output.play(settings)
        val fallback = Shadows.shadowOf(manager).allNotifications.single()
        assertEquals(RestSoundProvider.uri(context), manager.getNotificationChannel(fallback.channelId).sound)
        assertEquals(2, directCalls)
    }

    @Test fun skippingCountdownStopsItAndReleasesWakeProtectionWithoutLaterPlayback() {
        val controller = Robolectric.buildService(RestPlaybackService::class.java).create()
        try {
            val service = controller.get()
            var deliveries = 0
            service.commandHandler = { _, _ -> deliveries++ }
            service.onStartCommand(countdown(10_000), 0, 1)
            scheduler.runCurrent()
            service.onStartCommand(Intent(RestPlaybackService.ACTION_CANCEL_REST), 0, 2)
            scheduler.runCurrent()
            scheduler.advanceTimeBy(20_000); scheduler.runCurrent()
            assertEquals(0, deliveries)
            assertFalse(ShadowPowerManager.getLatestWakeLock().isHeld)
            assertTrue(Shadows.shadowOf(service).isStoppedBySelf)
        } finally { controller.destroy(); scheduler.runCurrent() }
    }

    @Test fun testTokenIsSingleUseAndReplacementOrDisableInvalidatesThePreviousTest() {
        val old = RestAlertTests.schedule(context)
        val current = RestAlertTests.schedule(context)
        assertFalse(RestAlertTests.consume(context, old))
        assertTrue(RestAlertTests.consume(context, current))
        assertFalse(RestAlertTests.consume(context, current))
        val cancelled = RestAlertTests.schedule(context)
        RestAlertTests.clear(context)
        assertFalse(RestAlertTests.consume(context, cancelled))
    }

    @Test fun independentTestKeepsTheWorkoutCountdownAndItsBackupCannotRingTwice() {
        val controller = Robolectric.buildService(RestPlaybackService::class.java).create()
        try {
            val service = controller.get()
            val commands = mutableListOf<String?>()
            service.commandHandler = { command, output -> commands += command.action; output.play(AppSettings()) }
            service.alertOutput = object : RestAlertOutput {
                override suspend fun play(settings: AppSettings) = AlertPlayback(true, true, false, false)
            }
            service.onStartCommand(countdown(30_000), 0, 1)
            val token = RestAlertTests.schedule(context)
            val test = Intent(RestPlaybackService.ACTION_TEST_COUNTDOWN)
                .putExtra(AndroidRestTimer.EXTRA_TEST_TOKEN, token)
                .putExtra(AndroidRestTimer.EXTRA_DEADLINE, System.currentTimeMillis() + 10_000)
            service.onStartCommand(test, 0, 2)
            scheduler.runCurrent(); scheduler.advanceTimeBy(12_000); scheduler.runCurrent()
            assertEquals(listOf(RestPlaybackService.ACTION_TEST), commands)
            assertFalse(Shadows.shadowOf(service).isStoppedBySelf)
            service.onStartCommand(Intent(test).setAction(RestPlaybackService.ACTION_TEST), 0, 3)
            scheduler.runCurrent()
            assertEquals(1, commands.size)
            scheduler.advanceTimeBy(20_000); scheduler.runCurrent()
            assertEquals(listOf(RestPlaybackService.ACTION_TEST, RestPlaybackService.ACTION_EXPIRE), commands)
            assertTrue(Shadows.shadowOf(service).isStoppedBySelf)
        } finally { controller.destroy(); scheduler.runCurrent() }
    }

    @Test fun bannerConfigurationDoesNotRaiseAChannelTheUserLowered() {
        val notifications = RestNotifications(context)
        val channel = notifications.ensureBannerChannel()
        channel.importance = NotificationManager.IMPORTANCE_LOW
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.deleteNotificationChannel(channel.id)
        manager.createNotificationChannel(channel)
        assertEquals(NotificationManager.IMPORTANCE_LOW, notifications.ensureBannerChannel().importance)
        assertFalse(notifications.popupAllowed())
    }

    private fun countdown(afterMillis: Long) = Intent(RestPlaybackService.ACTION_COUNTDOWN)
        .putExtra(AndroidRestTimer.EXTRA_SESSION, java.util.UUID.randomUUID().toString())
        .putExtra(AndroidRestTimer.EXTRA_DEADLINE, Instant.now().toEpochMilli() + afterMillis)
}
