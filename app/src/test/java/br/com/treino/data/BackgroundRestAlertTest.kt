package br.com.treino.data

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.data.timer.*
import br.com.treino.domain.model.AppSettings
import br.com.treino.importexport.BackupFixture
import br.com.treino.ui.TestSettings
import java.time.Clock
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35], application = Application::class)
class BackgroundRestAlertTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val notifications get() = context.getSystemService(NotificationManager::class.java)
    @Before fun setup() {
        if (Build.VERSION.SDK_INT >= 33) Shadows.shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        context.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, 7, 0)
    }

    @Test fun backgroundExpiryHandsMediaChimeToSystemExactlyOnceWithoutAnActivityOrPlayer() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TreinoDatabase::class.java).build()
        try {
            val settings = TestSettings(AppSettings())
            val fixture = BackupFixture.document(true)
            val deadline = fixture.sessions.single { it.finishedAt == null }.restEndsAt!!
            val clock = Clock.fixed(deadline, ZoneOffset.UTC)
            val maintenance = RoomDataMaintenance(db, settings, Clock.fixed(BackupFixture.at, ZoneOffset.UTC))
            maintenance.restore(maintenance.preview(fixture))
            val sessions = RoomSessionRepository(db, clock)
            var foregroundCalls = 0
            val foreground = object : RestAlertOutput {
                override suspend fun play(settings: AppSettings): AlertPlayback {
                    foregroundCalls++; error("No foreground media request is allowed")
                }
            }
            val timer = AndroidRestTimer(context, sessions, settings, clock, RoutedRestAlert(context, { false }, foreground, RestNotifications(context)))
            timer.expire(BackupFixture.id(19), deadline)
            timer.expire(BackupFixture.id(19), deadline)
            assertEquals(0, foregroundCalls)
            val posted = Shadows.shadowOf(notifications).allNotifications.single()
            assertEquals(Notification.CATEGORY_ALARM, posted.category)
            assertEquals("Descanso concluído", posted.extras.getString(Notification.EXTRA_TITLE))
            val channel = notifications.getNotificationChannel(posted.channelId)
            assertEquals(RestSoundProvider.uri(context),channel.sound)
            assertEquals(AudioAttributes.USAGE_ALARM, channel.audioAttributes.usage)
            assertArrayEquals(longArrayOf(0, 180, 110, 260), channel.vibrationPattern)
            assertTrue(channel.shouldVibrate())
            assertNotNull(posted.contentIntent)
            assertEquals(deadline, sessions.getSession(BackupFixture.id(19))!!.restExpiredAt)
        } finally { db.close() }
    }

    @Test fun foregroundKeepsTheDirectHeadphoneOutputAndDoesNotPostADuplicateNotification() = runBlocking {
        var calls = 0
        val output = object : RestAlertOutput {
            override suspend fun play(settings: AppSettings): AlertPlayback {
                calls++; return AlertPlayback(true, true, false, false)
            }
        }
        RoutedRestAlert(context, { true }, output).play(AppSettings())
        assertEquals(1, calls)
        assertTrue(Shadows.shadowOf(notifications).allNotifications.isEmpty())
    }

    @Test fun separateChannelsRespectSoundAndVibrationChoicesAndAndroidOverrides() = runBlocking {
        val output = RestNotifications(context)
        val soundOnly = AppSettings(vibrationEnabled = false)
        val silentSound = AppSettings(timerSoundEnabled = false)
        val sound = output.ensureChannel(soundOnly)
        val vibration = output.ensureChannel(silentSound)
        assertNotEquals(sound.id, vibration.id)
        assertFalse(sound.shouldVibrate()); assertNotNull(sound.sound)
        assertTrue(vibration.shouldVibrate()); assertNull(vibration.sound)
        assertFalse(output.play(AppSettings(false, false)).sounded)
        val silentNotice = Shadows.shadowOf(notifications).allNotifications.single()
        val silentChannel = notifications.getNotificationChannel(silentNotice.channelId)
        assertNull(silentChannel.sound); assertFalse(silentChannel.shouldVibrate())
        // A blocked channel is reported, never replaced with a new ID to bypass the user.
        sound.importance = NotificationManager.IMPORTANCE_NONE
        notifications.deleteNotificationChannel(sound.id)
        notifications.createNotificationChannel(sound)
        assertFalse(output.allowed(soundOnly))
        assertTrue(output.play(soundOnly).failed)
    }

    @Test fun deniedNotificationPermissionIsDetectedWithoutClaimingTheChimePlayed() = runBlocking {
        if (Build.VERSION.SDK_INT < 33) return@runBlocking
        Shadows.shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val output = RestNotifications(context)
        assertFalse(output.allowed(AppSettings()))
        val result = output.play(AppSettings())
        assertTrue(result.failed); assertFalse(result.sounded); assertFalse(result.vibrated)
        assertTrue(Shadows.shadowOf(notifications).allNotifications.isEmpty())
    }

    @Test fun disablingTimerCancelsAPostedAlertAndSuppressesBackgroundOutput() = runBlocking {
        val output = RestNotifications(context)
        output.play(AppSettings())
        assertEquals(1, Shadows.shadowOf(notifications).allNotifications.size)
        output.cancel()
        output.play(AppSettings(restTimerEnabled = false))
        assertTrue(Shadows.shadowOf(notifications).allNotifications.isEmpty())
    }
}
