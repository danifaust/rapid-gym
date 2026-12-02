package br.com.treino.data.timer

import android.content.Context
import android.media.*
import android.os.*
import br.com.treino.R
import br.com.treino.domain.model.AppSettings
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Separate output paths: an unavailable vibrator must never silence the chime. */
interface RestAlertOutput {
    suspend fun play(settings: AppSettings): AlertPlayback
}

data class AlertPlayback(val vibrated: Boolean, val sounded: Boolean, val volumeMuted: Boolean, val failed: Boolean)

class AndroidRestAlert(private val context: Context) : RestAlertOutput {
    private val mutex = Mutex()
    override suspend fun play(settings: AppSettings): AlertPlayback = mutex.withLock {
        withContext(Dispatchers.Main) {
            val expiresAt = SystemClock.elapsedRealtime() + 3_000
            var vibrated = false
            var sounded = false
            var failed = false
            val audio = context.getSystemService(AudioManager::class.java)
            val muted = settings.timerSoundEnabled && audio.getStreamVolume(AudioManager.STREAM_ALARM) == 0
            if (settings.vibrationEnabled) {
                try {
                    val vibrator = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
                        else context.getSystemService(Vibrator::class.java)
                    if (vibrator?.hasVibrator() == true) {
                        val effect = VibrationEffect.createWaveform(longArrayOf(0, 180, 110, 260), -1)
                        if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(effect, VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_ALARM).build())
                        else {
                            @Suppress("DEPRECATION")
                            vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                        }
                        vibrated = true
                    } else failed = true
                } catch (_: RuntimeException) { failed = true }
            }
            if (settings.timerSoundEnabled) {
                try {
                    playChime(audio, expiresAt)
                    sounded = !muted
                } catch (error: Exception) {
                    if (error is CancellationException && error !is TimeoutCancellationException) throw error
                    failed = true
                }
            }
            AlertPlayback(vibrated, sounded, muted, failed)
        }
    }

    private suspend fun playChime(audio: AudioManager, expiresAt: Long) {
        // Treat the timer as an alarm rather than competing as another media application.
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes).setOnAudioFocusChangeListener { }.build()
        var focused = false
        val player = MediaPlayer()
        try {
            focused = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            check(focused) { "Audio focus denied" }
            check(SystemClock.elapsedRealtime() < expiresAt) { "Alert expired before preparation" }
            player.setAudioAttributes(attributes)
            context.resources.openRawResourceFd(R.raw.rest_chime).use { asset ->
                player.setDataSource(asset.fileDescriptor, asset.startOffset, asset.length)
            }
            player.setVolume(0.8f, 0.8f)
            withTimeout((expiresAt - SystemClock.elapsedRealtime()).coerceAtLeast(1)) {
                suspendCancellableCoroutine<Unit> { continuation ->
                    player.setOnPreparedListener {
                        if (continuation.isActive && android.os.SystemClock.elapsedRealtime() <= expiresAt) player.start()
                        else if (continuation.isActive) continuation.resumeWith(Result.failure(IllegalStateException("Alert preparation expired")))
                    }
                    player.setOnCompletionListener { if (continuation.isActive) continuation.resumeWith(Result.success(Unit)) }
                    player.setOnErrorListener { _, what, extra ->
                        if (continuation.isActive) continuation.resumeWith(Result.failure(IllegalStateException("Chime playback failed: $what/$extra")))
                        true
                    }
                    player.prepareAsync()
                }
            }
        } finally {
            player.release()
            if (focused) audio.abandonAudioFocusRequest(focus)
        }
    }
}
