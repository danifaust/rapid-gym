package br.com.treino.data.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.app.AlarmManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import br.com.treino.TreinoApplication
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

class RestAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val permissionChanged = Build.VERSION.SDK_INT >= 31 && intent.action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        val test = intent.action == AndroidRestTimer.ACTION_TEST
        val exercise = intent.action == TimedExerciseTimer.ACTION
        if (intent.action != AndroidRestTimer.ACTION_REST && !permissionChanged && !test && !exercise) return
        val id = runCatching { UUID.fromString(intent.getStringExtra(AndroidRestTimer.EXTRA_SESSION)) }.getOrNull()
        if (!permissionChanged && !test && (id == null || !intent.hasExtra(AndroidRestTimer.EXTRA_DEADLINE))) return
        val deadline = Instant.ofEpochMilli(intent.getLongExtra(AndroidRestTimer.EXTRA_DEADLINE, 0))
        val application = context.applicationContext as? TreinoApplication ?: return
        if (!permissionChanged) {
            RestAlertStatus.record(context, br.com.treino.R.string.rest_status_received)
        }
        // AlarmManager's receiver wake lock ends when onReceive returns; keep only this short
        // database/notification handoff awake while the screen is off. The OS then owns audio.
        val wakeLock = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Treino:RestAlert").apply { acquire(10_000) }
        val result = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
              withTimeout(8_000) {
                if (permissionChanged) {
                    application.container.restTimer.setEnabled(application.container.settings.settings.first().restTimerEnabled)
                    application.container.restTimer.reschedule()
                    application.container.restTimer.sync(application.container.sessions.observeActiveSession().first())
                    application.container.exerciseTimer.countdown.value?.let { application.container.exerciseTimer.resume(it.sessionId) }
                } else {
                    val delay = java.time.Duration.between(deadline, Instant.now()).seconds
                    val action = when {
                        test -> RestPlaybackService.ACTION_TEST
                        exercise -> RestPlaybackService.ACTION_EXERCISE_EXPIRE
                        else -> RestPlaybackService.ACTION_EXPIRE
                    }
                    // Give the player first claim, but still hand the alert to Android if the service is deferred.
                    if (!RestAlertVisibility.resumed && delay in 0..120 && RestPlaybackService.start(context, intent, action)) {
                        kotlinx.coroutines.delay(750)
                    }
                    val notifications = RestNotifications(context, id, exercise = exercise)
                    if (test) {
                        if (RestAlertTests.consume(context, intent.getStringExtra(AndroidRestTimer.EXTRA_TEST_TOKEN))) notifications.play(application.container.settings.settings.first())
                    } else if (exercise) {
                        application.container.exerciseTimer.expire(intent.getStringExtra(TimedExerciseTimer.EXTRA_TOKEN), notifications)
                    } else application.container.restTimer.expireWith(id!!, deadline, BannerRestAlert(context, background = notifications), maxDelaySeconds=120)
                }
              }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Log.w("RestAlarm", "Unable to acknowledge rest alarm", error)
            } finally {
                if (wakeLock.isHeld) wakeLock.release()
                result.finish()
            }
        }
    }
}
