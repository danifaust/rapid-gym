package br.com.treino.data.timer

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import br.com.treino.MainActivity
import br.com.treino.R
import br.com.treino.domain.model.AppSettings
import java.util.UUID

/** Only an actually resumed activity can safely request media audio focus on Android 15. */
object RestAlertVisibility {
    @Volatile var resumed: Boolean = false
}

class RoutedRestAlert(
    private val context: Context,
    private val isForeground: () -> Boolean = { RestAlertVisibility.resumed },
    private val foreground: RestAlertOutput = AndroidRestAlert(context),
    private val background: RestAlertOutput = ServiceRestAlert(context),
) : RestAlertOutput {
    override suspend fun play(settings: AppSettings): AlertPlayback {
        if (!settings.restTimerEnabled) return AlertPlayback(false, false, false, false)
        return if (isForeground()) foreground.play(settings)
        else background.play(settings)
    }
}

class ServiceRestAlert(private val context: Context) : RestAlertOutput {
    override suspend fun play(settings: AppSettings): AlertPlayback {
        if (!settings.restTimerEnabled) return AlertPlayback(false, false, false, false)
        return if (RestPlaybackService.start(context, Intent(), RestPlaybackService.ACTION_PLAY)) AlertPlayback(false, false, false, false)
        else {
            val notifications=RestNotifications(context)
            val result=notifications.play(settings)
            if(!result.failed && notifications.soundIssue(settings)==null)RestAlertStatus.record(context,R.string.rest_status_service_fallback)
            result
        }
    }
}

/** The OS owns alarm output and heads-up delivery while another app is foreground. */
class RestNotifications(context: Context, private val sessionId: UUID? = null, private val exercise: Boolean = false) : RestAlertOutput {
    private val context=br.com.treino.ui.localization.AppLocales.wrap(context)
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    fun channelId(settings: AppSettings) = "rest_alarm_v2_${if (settings.timerSoundEnabled) 1 else 0}_${if (settings.vibrationEnabled) 1 else 0}"

    fun ensureChannel(settings: AppSettings): NotificationChannel {
        val id = channelId(settings)
        manager.getNotificationChannel(id)?.let {return it}
        val suffix="${if(settings.timerSoundEnabled)1 else 0}_${if(settings.vibrationEnabled)1 else 0}"
        val sources=listOfNotNull(manager.getNotificationChannel("rest_alarm_v1_$suffix"),manager.getNotificationChannel("rest_media_v1_$suffix"))
        val previous=sources.firstOrNull()
        val visual = manager.getNotificationChannel("rest_heads_up_v1")
        // An app-created silent legacy channel is not evidence that the user chose silence.
        // On old APIs without user-choice metadata, retain the conservative legacy behavior.
        val importance=(sources+listOfNotNull(visual)).filter {
            Build.VERSION.SDK_INT<29 || it.hasUserSetImportance() || it.importance==NotificationManager.IMPORTANCE_NONE
        }.fold(NotificationManager.IMPORTANCE_HIGH) {value,channel->minOf(value,channel.importance)}
        val name = context.getString(when {
            settings.timerSoundEnabled && settings.vibrationEnabled -> R.string.rest_channel_both
            settings.timerSoundEnabled -> R.string.rest_channel_sound
            settings.vibrationEnabled -> R.string.rest_channel_vibration
            else -> R.string.rest_channel_silent
        })
        val channel = NotificationChannel(id, name, importance).apply {
            description = context.getString(R.string.rest_banner_hint)
            val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            val explicitSound=if(Build.VERSION.SDK_INT>=30)sources.firstOrNull {it.hasUserSetSound()}else previous
            val oldSound=explicitSound?.sound
            val ownOldResource=oldSound?.scheme=="android.resource" && oldSound.authority==context.packageName
            val chime=RestSoundProvider.uri(context)
            setSound(when {
                !settings.timerSoundEnabled->null
                explicitSound!=null && !ownOldResource->oldSound
                else->chime
            },attributes)
            enableVibration(settings.vibrationEnabled && (previous?.shouldVibrate() ?: true))
            if (shouldVibrate()) vibrationPattern = previous?.vibrationPattern ?: longArrayOf(0, 180, 110, 260)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
        return manager.getNotificationChannel(id)
    }

    fun allowed(settings: AppSettings): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        return manager.areNotificationsEnabled() && ensureChannel(settings).importance != NotificationManager.IMPORTANCE_NONE
    }
    fun ensureBannerChannel(settings: AppSettings = AppSettings()) = ensureChannel(settings)
    fun bannerAllowed(settings: AppSettings = AppSettings()) = allowed(settings)
    fun popupAllowed(settings: AppSettings = AppSettings()) = allowed(settings) && ensureChannel(settings).importance >= NotificationManager.IMPORTANCE_HIGH

    fun soundIssue(settings: AppSettings): Int? {
        if(!settings.restTimerEnabled || !settings.timerSoundEnabled)return null
        if(!allowed(settings))return R.string.rest_notifications_hint
        val channel=ensureChannel(settings)
        return when {
            channel.importance<NotificationManager.IMPORTANCE_DEFAULT->R.string.rest_sound_channel_quiet
            channel.sound==null->R.string.rest_sound_channel_muted
            context.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM)==0->R.string.rest_alert_alarm_muted
            manager.currentInterruptionFilter==NotificationManager.INTERRUPTION_FILTER_NONE && !channel.canBypassDnd()->R.string.rest_sound_dnd
            else->null
        }
    }

    internal fun canPlayBundledChime(settings: AppSettings): Boolean {
        if (!settings.timerSoundEnabled || soundIssue(settings) != null) return false
        val original = ensureChannel(settings)
        if (original.sound != RestSoundProvider.uri(context)) return false
        val banner = visualChannel(original)
        return banner.sound == null && banner.importance <= original.importance &&
            (!banner.shouldVibrate() || original.shouldVibrate())
    }

    private fun visualChannel(original: NotificationChannel): NotificationChannel {
        val id = "rest_visual_v1_${original.id}"
        return manager.getNotificationChannel(id) ?: NotificationChannel(
            id, context.getString(R.string.rest_notification_title), original.importance
        ).apply {
            setSound(null, original.audioAttributes)
            enableVibration(original.shouldVibrate())
            if (shouldVibrate()) vibrationPattern = original.vibrationPattern
            lockscreenVisibility = original.lockscreenVisibility
            manager.createNotificationChannel(this)
        }
    }

    override suspend fun play(settings: AppSettings): AlertPlayback = post(settings)

    internal fun post(settings: AppSettings, soundAlreadyPlayed: Boolean = false): AlertPlayback {
        if (!exercise && !settings.restTimerEnabled) return AlertPlayback(false, false, false, false)
        if (!allowed(settings)) {
            RestAlertStatus.record(context,R.string.rest_status_notification_blocked)
            return AlertPlayback(false, false, false, true)
        }
        val original = ensureChannel(settings)
        val channel = if (soundAlreadyPlayed) visualChannel(original) else original
        val open = WorkoutNotificationIntent.pending(context, sessionId)
        val notification = Notification.Builder(context, channel.id).setSmallIcon(R.drawable.rapid_gym_notification)
            .setContentTitle(context.getString(if (exercise) R.string.exercise_timer_goal_reached else R.string.rest_notification_title))
            .setContentText("00:00")
            .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(false)
            .setContentIntent(open).setAutoCancel(true).setTimeoutAfter(120_000)
            .addAction(Notification.Action.Builder(null, context.getString(R.string.rest_return_to_workout), open).build())
            .build()
        return try {
            val notificationId = if (exercise) EXERCISE_NOTIFICATION_ID else NOTIFICATION_ID
            manager.cancel(notificationId)
            manager.notify(notificationId, notification)
            val muted = settings.timerSoundEnabled && context.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM) == 0
            val audible = channel.importance >= NotificationManager.IMPORTANCE_DEFAULT
            val issue=soundIssue(settings)
            RestAlertStatus.record(context,issue ?: if (soundAlreadyPlayed) R.string.rest_status_completed else R.string.rest_status_notification_sent)
            AlertPlayback(settings.vibrationEnabled && channel.shouldVibrate() && audible,
                settings.timerSoundEnabled && channel.sound != null && audible && !muted, muted, false)
        } catch (_: SecurityException) { RestAlertStatus.record(context,R.string.rest_status_notification_blocked);AlertPlayback(false, false, false, true) }
    }

    fun cancel() { manager.cancel(NOTIFICATION_ID) }
    companion object {
        const val NOTIFICATION_ID = 7002
        private const val EXERCISE_NOTIFICATION_ID = 7004
    }
}

/** Media playback in the live foreground service does not rely on an OEM playing a channel sound. */
internal class ServiceCompletionAlert(
    private val context: Context,
    private val audio: RestAlertOutput,
    private val notifications: RestNotifications,
    private val resumed: () -> Boolean = { RestAlertVisibility.resumed },
) : RestAlertOutput {
    override suspend fun play(settings: AppSettings): AlertPlayback {
        if (!settings.restTimerEnabled) return AlertPlayback(false, false, false, false)
        if (resumed()) return BannerRestAlert(context, audio, notifications).play(settings)
        if (!notifications.canPlayBundledChime(settings)) return notifications.play(settings)

        // Let the notification handle vibration. Only one of the player or OS channel handles sound.
        RestAlertStatus.record(context, R.string.rest_status_playing)
        val audioResult = audio.play(settings.copy(vibrationEnabled = false))
        if (!audioResult.sounded) return notifications.play(settings)
        val banner = notifications.post(settings, soundAlreadyPlayed = true)
        return audioResult.copy(vibrated = banner.vibrated, failed = audioResult.failed || banner.failed)
    }
}

/** A background completion has one system-owned alarm; it never starts a second app player. */
class BannerRestAlert(
    private val context: Context,
    private val audio: RestAlertOutput = AndroidRestAlert(context),
    private val background: RestAlertOutput = RestNotifications(context),
) : RestAlertOutput {
    override suspend fun play(settings: AppSettings): AlertPlayback {
        if (!settings.restTimerEnabled) return AlertPlayback(false, false, false, false)
        if (!RestAlertVisibility.resumed) {
            return background.play(settings)
        }
        RestAlertStatus.record(context, R.string.rest_status_playing)
        val result = audio.play(settings)
        RestAlertStatus.record(context, when {
            result.volumeMuted -> R.string.rest_alert_alarm_muted
            result.failed -> R.string.rest_status_output_failed
            else -> R.string.rest_status_completed
        })
        return result
    }
}
