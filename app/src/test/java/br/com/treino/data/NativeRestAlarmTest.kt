package br.com.treino.data

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import br.com.treino.MainActivity
import br.com.treino.data.timer.*
import br.com.treino.domain.model.AppSettings
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35], application = Application::class)
class NativeRestAlarmTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private var players = 0
    @Before fun setup() {
        RestAlertVisibility.resumed = false
        if (Build.VERSION.SDK_INT >= 33) Shadows.shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        context.getSystemService(AudioManager::class.java).apply {
            setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
        }
        // Simulate an app-player focus request being rejected while another app owns audio.
        Shadows.shadowOf(context.getSystemService(AudioManager::class.java)).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        ShadowMediaPlayer.setCreateListener { _, _ -> players++ }
    }
    @After fun close() { RestAlertVisibility.resumed = false; ShadowMediaPlayer.resetStaticState() }

    @Test fun anotherAppReceivesOneSystemAlarmWithoutAnAppPlayerOrMediaFocusRequest() = runBlocking {
        var appOutputCalls = 0
        val output = BannerRestAlert(context, object : RestAlertOutput {
            override suspend fun play(settings: AppSettings): AlertPlayback { appOutputCalls++; error("App player must not run behind another app") }
        })
        val result = output.play(AppSettings())
        assertEquals(0, appOutputCalls); assertEquals(0, players)
        assertTrue(result.sounded); assertTrue(result.vibrated); assertFalse(result.volumeMuted)
        val posted = Shadows.shadowOf(manager).allNotifications.single()
        val channel = manager.getNotificationChannel(posted.channelId)
        assertEquals(Notification.CATEGORY_ALARM, posted.category)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertEquals(AudioAttributes.USAGE_ALARM, channel.audioAttributes.usage)
        assertNotNull(channel.sound)
        assertArrayEquals(longArrayOf(0, 180, 110, 260), channel.vibrationPattern)
        assertNull(Shadows.shadowOf(context.getSystemService(AudioManager::class.java)).lastAudioFocusRequest)
    }

    @Test fun tappingTheNoticeOnlyOpensTheAppAndNeverDispatchesAnotherPlayback() = runBlocking {
        BannerRestAlert(context).play(AppSettings())
        val notice = Shadows.shadowOf(manager).allNotifications.single()
        RestAlertVisibility.resumed = true
        notice.contentIntent.send()
        val opened = Shadows.shadowOf(context).nextStartedActivity
        assertEquals(MainActivity::class.java.name, opened.component!!.className)
        assertNull(Shadows.shadowOf(context).nextStartedService)
        assertEquals(0, players)
        assertEquals(1, Shadows.shadowOf(manager).allNotifications.size)
    }

    @Test fun foregroundUsesOneDirectOutputAndDoesNotPostASecondAudibleNotification() = runBlocking {
        RestAlertVisibility.resumed = true
        var foregroundCalls = 0
        val output = BannerRestAlert(context, object : RestAlertOutput {
            override suspend fun play(settings: AppSettings): AlertPlayback { foregroundCalls++; return AlertPlayback(true, true, false, false) }
        }, object : RestAlertOutput {
            override suspend fun play(settings: AppSettings): AlertPlayback = error("No second sound source")
        })
        output.play(AppSettings())
        assertEquals(1, foregroundCalls)
        assertTrue(Shadows.shadowOf(manager).allNotifications.isEmpty())
    }

    @Test fun alarmCategoryMigrationPreservesPriorBlockedImportanceAndMutedOutputs() {
        val visual=NotificationChannel("rest_heads_up_v1", "Old banner", NotificationManager.IMPORTANCE_LOW)
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Unit>(visual,"lockFields",org.robolectric.util.ReflectionHelpers.ClassParameter.from(Integer.TYPE,4))
        manager.createNotificationChannel(visual)
        manager.createNotificationChannel(NotificationChannel("rest_media_v1_1_1", "Old media", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            enableVibration(false)
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Unit>(this,"lockFields",org.robolectric.util.ReflectionHelpers.ClassParameter.from(Integer.TYPE,32))
        })
        val output = RestNotifications(context)
        val native = output.ensureChannel(AppSettings())
        assertEquals(NotificationManager.IMPORTANCE_LOW, native.importance)
        assertNull(native.sound); assertFalse(native.shouldVibrate())
        assertEquals(AudioAttributes.USAGE_ALARM, native.audioAttributes.usage)
        assertFalse(output.popupAllowed())
    }
}
