package br.com.treino.data.timer

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import br.com.treino.R
import br.com.treino.domain.model.SetStatus
import br.com.treino.domain.model.WorkoutSession
import br.com.treino.domain.repository.RestTimer
import br.com.treino.domain.repository.SessionRepository
import br.com.treino.domain.usecase.WorkoutCommandQueue
import br.com.treino.ui.localization.AppLocales
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Uses the same clock in the foreground and in the alarm receiver. */
class WorkoutIdleMonitor(
    private val context: Context,
    private val sessions: SessionRepository,
    private val exerciseTimer: TimedExerciseTimer,
    private val restTimer: RestTimer,
    private val writes: WorkoutCommandQueue,
    private val onWorkoutSaved: () -> Unit,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val storage = context.getSharedPreferences("workout_idle", Context.MODE_PRIVATE)
    private val checkLock = Mutex()
    private val notificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val alarms get() = context.getSystemService(AlarmManager::class.java)
    private val mutableWarning = MutableStateFlow<UUID?>(null)
    val warning = mutableWarning.asStateFlow()
    private var nextAlarm: Instant? = null

    suspend fun observe() {
        combine(sessions.observeActiveSession(), exerciseTimer.countdown) { session, _ -> session }
            .collect { check() }
    }

    fun interaction() {
        storage.getString(SESSION, null)?.let { runCatching { UUID.fromString(it) }.getOrNull() }?.let(::interactionFor)
    }

    @Synchronized
    fun interactionFor(id: UUID) {
        if (storage.getString(SESSION, null) != id.toString()) return
        storage.edit {
            putLong(ACTIVITY, clock.millis())
            remove(WARNED_AT)
        }
        clearWarning()
        // The existing alarm can fire early. It checks the new timestamp before acting.
    }

    suspend fun checkTrackedWorkout() {
        if (storage.contains(SESSION)) check()
    }

    suspend fun onAlarm() = check(reschedule = true)

    private suspend fun check(reschedule: Boolean = false) = checkLock.withLock {
        if (reschedule) nextAlarm = null
        try {
            evaluate()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("WorkoutIdle", "Unable to check workout inactivity", error)
            arm(clock.instant().plusSeconds(60))
        }
    }

    private suspend fun evaluate() {
        val session = sessions.observeActiveSession().first()
        if (session == null) {
            storage.edit { clear() }
            clearWarning()
            arm(null)
            return
        }

        val now = clock.instant()
        val recorded = activityFor(session, now)
        val lastSet = session.exercises.asSequence().flatMap { it.sets.asSequence() }
            .filter { it.status == SetStatus.COMPLETED }.mapNotNull { it.completedAt }.maxOrNull()
        val timed = currentExercise(session)
        val anchor = maxOf(recorded, lastSet ?: session.startedAt, timed?.deadline ?: session.startedAt)

        when {
            now >= anchor.plus(FINISH_AFTER) -> {
                val cutoff = now.minus(FINISH_AFTER)
                val saved = writes.submit {
                    sessions.finishIdleSession(session.id, cutoff) {
                        stillIdle(session.id, cutoff) &&
                            currentExercise(session)?.deadline?.let { it <= cutoff } != false
                    }.also { finished ->
                        if (finished) {
                            restTimer.sync(null)
                            onWorkoutSaved()
                            exerciseTimer.stop(session.id)
                        }
                    }
                }.await()
                if (saved) {
                    clearWarning()
                    arm(null)
                } else arm(now.plusSeconds(5))
            }
            now >= anchor.plus(WARN_AFTER) -> {
                showWarning(session.id, recorded, anchor)
                arm(anchor.plus(FINISH_AFTER))
            }
            else -> {
                clearWarning()
                arm(anchor.plus(WARN_AFTER))
            }
        }
    }

    /** Start fresh on upgrade or restore when no interaction timestamp exists for this workout. */
    @Synchronized
    private fun activityFor(session: WorkoutSession, now: Instant): Instant {
        if (storage.getString(SESSION, null) != session.id.toString()) {
            storage.edit {
                putString(SESSION, session.id.toString())
                putLong(ACTIVITY, now.toEpochMilli())
                remove(WARNED_AT)
            }
        }
        return Instant.ofEpochMilli(storage.getLong(ACTIVITY, now.toEpochMilli()))
    }

    private fun stillIdle(id: UUID, cutoff: Instant): Boolean =
        storage.getString(SESSION, null) == id.toString() &&
            storage.getLong(ACTIVITY, Long.MAX_VALUE) <= cutoff.toEpochMilli()

    private fun currentExercise(session: WorkoutSession) = exerciseTimer.countdown.value?.takeIf { timer ->
        timer.sessionId == session.id && session.exercises.any { exercise ->
            exercise.sets.any { it.id == timer.setId && (it.status == SetStatus.PENDING || it.status == SetStatus.ACTIVE) }
        }
    }

    @Synchronized
    private fun showWarning(id: UUID, recorded: Instant, anchor: Instant) {
        if (!stillIdle(id, recorded)) return
        mutableWarning.value = id
        val marker = anchor.toEpochMilli()
        if (storage.getLong(WARNED_AT, Long.MIN_VALUE) == marker) return
        storage.edit { putLong(WARNED_AT, marker) }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) return
        if (!notificationManager.areNotificationsEnabled()) return

        val localized = AppLocales.wrap(context)
        notificationManager.createNotificationChannel(NotificationChannel(CHANNEL,
            localized.getString(R.string.workout_idle_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 7012, WorkoutNotificationIntent.intent(context, id)
            .putExtra(EXTRA_CONTINUE, true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val body = localized.getString(R.string.workout_idle_warning)
        val notification = Notification.Builder(localized, CHANNEL)
            .setSmallIcon(R.drawable.rapid_gym_notification)
            .setContentTitle(localized.getString(R.string.workout_idle_title))
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, localized.getString(R.string.workout_idle_continue), open).build())
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .build()
        notificationManager.notify(NOTIFICATION, notification)
    }

    private fun clearWarning() {
        mutableWarning.value = null
        notificationManager.cancel(NOTIFICATION)
    }

    private fun arm(at: Instant?) {
        if (nextAlarm == at) return
        val alarm = PendingIntent.getBroadcast(context, 7012, Intent(context, WorkoutIdleReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (at == null) alarms.cancel(alarm)
        else try {
            if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), alarm)
            } else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), alarm)
        } catch (_: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), alarm)
        }
        nextAlarm = at
    }

    companion object {
        const val ACTION = "br.com.treino.CHECK_WORKOUT_IDLE"
        const val EXTRA_CONTINUE = "workout_idle_continue"
        private const val SESSION = "session"
        private const val ACTIVITY = "last_interaction"
        private const val WARNED_AT = "warned_at"
        private const val CHANNEL = "workout_idle"
        private const val NOTIFICATION = 7012
        private val WARN_AFTER = Duration.ofMinutes(15)
        private val FINISH_AFTER = Duration.ofMinutes(30)
    }
}
