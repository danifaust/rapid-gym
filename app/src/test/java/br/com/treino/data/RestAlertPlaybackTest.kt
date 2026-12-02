package br.com.treino.data

import android.app.Application
import android.content.Context
import android.media.*
import android.os.Looper
import android.os.Vibrator
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.timer.*
import br.com.treino.domain.model.AppSettings
import java.time.Duration
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowMediaPlayer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class RestAlertPlaybackTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var scope: CoroutineScope
    private val players = mutableListOf<ShadowMediaPlayer>()
    @Before fun setup() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(1250, 0) }
        ShadowMediaPlayer.setCreateListener { _, shadow -> players += shadow }
        Shadows.shadowOf(vibrator()).setHasVibrator(true)
        context.getSystemService(AudioManager::class.java).apply {
            setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, 0)
            setStreamVolume(AudioManager.STREAM_ALARM, 7, 0)
        }
    }
    @After fun close() { scope.cancel(); ShadowMediaPlayer.resetStaticState() }
    private fun vibrator(): Vibrator = if (android.os.Build.VERSION.SDK_INT >= 31)
        context.getSystemService(android.os.VibratorManager::class.java).defaultVibrator else context.getSystemService(Vibrator::class.java)
    private fun play(settings: AppSettings): AlertPlayback {
        val result = scope.async { AndroidRestAlert(context).play(settings) }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        if (settings.timerSoundEnabled) {
            val player = players.single()
            assertEquals(AudioAttributes.USAGE_ALARM, player.audioAttributes.usage)
            assertEquals(0.8f, player.leftVolume, 0.0f)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertTrue(result.isCompleted)
        return runBlocking { result.await() }
    }
    @Test fun alarmChimeAndWaveformPlayEvenWhenNotificationVolumeIsZero() {
        val result = play(AppSettings(true, true))
        assertTrue(result.sounded); assertTrue(result.vibrated); assertFalse(result.failed)
        assertArrayEquals(longArrayOf(0, 180, 110, 260), Shadows.shadowOf(vibrator()).pattern)
        assertEquals(ShadowMediaPlayer.State.END, players.single().state)
    }
    @Test fun unavailableVibrationDoesNotPreventTheHeadphoneMediaChime() {
        Shadows.shadowOf(vibrator()).setHasVibrator(false)
        val result = play(AppSettings(true, true))
        assertFalse(result.vibrated); assertTrue(result.sounded); assertTrue(result.failed)
    }
    @Test fun mutedAlarmIsReportedAndVibrationStillRuns() {
        context.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        val result = play(AppSettings(true, true))
        assertTrue(result.volumeMuted); assertTrue(result.vibrated); assertFalse(result.sounded)
    }
    @Test fun disabledOutputsDoNotCreateAPlayerOrVibrate() {
        val result = play(AppSettings(false, false))
        assertTrue(players.isEmpty()); assertFalse(result.sounded); assertFalse(result.vibrated)
        assertFalse(Shadows.shadowOf(vibrator()).isVibrating)
    }
    @Test fun focusDenialIsReportedAndDoesNotClaimTheChimeWasPlayed() {
        Shadows.shadowOf(context.getSystemService(AudioManager::class.java)).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        val result = scope.async { AndroidRestAlert(context).play(AppSettings()) }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(result.isCompleted)
        val playback = runBlocking { result.await() }
        assertTrue(playback.failed); assertFalse(playback.sounded); assertTrue(playback.vibrated)
        assertEquals(ShadowMediaPlayer.State.END, players.single().state)
    }

    @Test fun preparationThatFinishesLateCannotStartTheChimeAfterReturningToTheApp() {
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(1250, 5000) }
        val result = scope.async { AndroidRestAlert(context).play(AppSettings()) }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(ShadowMediaPlayer.State.PREPARING, players.single().state)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4))
        assertTrue(result.isCompleted)
        val playback = runBlocking { result.await() }
        assertTrue(playback.failed); assertFalse(playback.sounded)
        assertEquals(ShadowMediaPlayer.State.END, players.single().state)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        assertEquals(ShadowMediaPlayer.State.END, players.single().state)
    }

}
