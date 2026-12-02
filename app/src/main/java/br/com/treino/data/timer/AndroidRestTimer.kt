package br.com.treino.data.timer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import br.com.treino.domain.model.WorkoutSession
import br.com.treino.domain.repository.*
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine

class AndroidRestTimer(
    private val context: Context,
    private val sessions: SessionRepository,
    private val settings: SettingsRepository,
    private val clock: Clock = Clock.systemUTC(),
    private val output: RestAlertOutput = RoutedRestAlert(context),
    private val deliveryScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : RestTimer {
    private var scheduled: Pair<UUID, Long>? = null
    private var initialized = false
    @Volatile private var enabled = true

    @Synchronized fun setEnabled(value: Boolean) {
        enabled = value
        if (!value) {
            sync(null)
            RestNotifications(context).cancel()
            RestPlaybackService.stopRest(context)
            RestAlertTests.clear(context)
            context.getSystemService(AlarmManager::class.java).cancel(testIntent())
        }
    }

    @Synchronized override fun sync(session: WorkoutSession?) {
        val next = session?.takeIf { enabled && it.finishedAt == null }?.restEndsAt?.let { session.id to it.toEpochMilli() }
        if (initialized && next == scheduled) return
        initialized = true
        scheduled = next
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = Intent(context, RestAlarmReceiver::class.java).apply {
            action = ACTION_REST
            next?.let { putExtra(EXTRA_SESSION, it.first.toString()); putExtra(EXTRA_DEADLINE, it.second) }
        }
        val pending = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarms.cancel(pending)
        if (next != null && next.second > clock.millis()) {
            try {
                if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
                    alarms.setAlarmClock(AlarmManager.AlarmClockInfo(next.second,WorkoutNotificationIntent.pending(context,next.first)),pending)
                } else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.second, pending)
            } catch (_: SecurityException) { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.second, pending) }
            RestAlertStatus.record(context, br.com.treino.R.string.rest_status_scheduled)
            RestPlaybackService.start(context, intent, RestPlaybackService.ACTION_COUNTDOWN)
        } else {
            RestPlaybackService.cancelRest(context)
        }
    }

    /** Observe independently of the workout destination, including changes restored from backup. */
    suspend fun observe() {
        combine(sessions.observeActiveSession(), settings.settings) { session, preferences -> session to preferences }
            .collect { (session, preferences) ->
                setEnabled(preferences.restTimerEnabled)
                if (!preferences.restTimerEnabled && session != null && (session.restEndsAt != null || session.restExpiredAt != null)) {
                    sessions.skipRest(session.id)
                }
                sync(session)
            }
    }

    override suspend fun expire(sessionId: UUID, deadline: Instant) {
        // Leaving the workout does not cancel delivery, but returning late must not ring anew.
        deliveryScope.async { expireWith(sessionId, deadline, output) }.await()
    }

    suspend fun expireWith(sessionId: UUID, deadline: Instant, delivery: RestAlertOutput, maxDelaySeconds: Long = 3) {
        coroutineScope {
            if (!sessions.consumeRest(sessionId, deadline)) return@coroutineScope
            if (Duration.between(deadline, clock.instant()).seconds !in 0..maxDelaySeconds) return@coroutineScope
            val preferences = settings.settings.first()
            val current = sessions.getSession(sessionId) ?: return@coroutineScope
            if (current.finishedAt != null || current.restExpiredAt != deadline) return@coroutineScope
            if (!preferences.restTimerEnabled) {
                sessions.skipRest(sessionId)
                return@coroutineScope
            }
            delivery.play(preferences)
        }
    }

    private fun testIntent() = PendingIntent.getBroadcast(context, 10,
        Intent(context, RestAlarmReceiver::class.java).setAction(ACTION_TEST), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun testInBackground() {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val at = clock.millis() + 10_000
        val token = RestAlertTests.schedule(context)
        val command = Intent(context, RestAlarmReceiver::class.java).setAction(ACTION_TEST)
            .putExtra(EXTRA_TEST_TOKEN, token).putExtra(EXTRA_DEADLINE, at)
        val pending = PendingIntent.getBroadcast(context, 10, command, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarms.cancel(pending)
        try {
            if (exactAlarmsAllowed()) alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at,WorkoutNotificationIntent.pending(context)),pending)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        } catch (_: SecurityException) { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending) }
        RestAlertStatus.record(context, br.com.treino.R.string.rest_status_test_scheduled)
        RestPlaybackService.start(context, command, RestPlaybackService.ACTION_TEST_COUNTDOWN)
    }

    suspend fun preview(): AlertPlayback = deliveryScope.async { output.play(settings.settings.first()) }.await()

    fun exactAlarmsAllowed(): Boolean = Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    @Synchronized fun reschedule() { initialized = false }

    companion object {
        const val ACTION_TEST = "br.com.treino.TEST_REST_ALARM"
        const val ACTION_REST = "br.com.treino.REST_FINISHED"
        const val EXTRA_TEST_TOKEN = "test_token"
        const val EXTRA_SESSION = "session_id"
        const val EXTRA_DEADLINE = "rest_deadline"
    }
}
