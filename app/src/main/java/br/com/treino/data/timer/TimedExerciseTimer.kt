package br.com.treino.data.timer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.edit
import br.com.treino.domain.model.SetStatus
import br.com.treino.domain.model.WorkoutSession
import br.com.treino.domain.repository.RestTimer
import br.com.treino.domain.repository.SessionRepository
import br.com.treino.domain.repository.SettingsRepository
import java.time.Clock
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ExerciseCountdown(
    val token: String,
    val sessionId: UUID,
    val setId: UUID,
    val startedAt: Instant,
    val goalSeconds: Int,
    val automaticRest: Boolean,
    val reached: Boolean = false,
) {
    val deadline: Instant get() = startedAt.plusSeconds(goalSeconds.toLong())
    fun remainingSeconds(now: Instant) = ((deadline.toEpochMilli() - now.toEpochMilli() + 999) / 1000)
        .coerceIn(0L, goalSeconds.toLong())
    fun elapsedSeconds(now: Instant) = ((now.toEpochMilli() - startedAt.toEpochMilli()) / 1000)
        .coerceIn(0L, Int.MAX_VALUE.toLong())
}

/** One persisted user-started timer. Both the alarm and service claim the same token. */
class TimedExerciseTimer(
    private val context: Context,
    private val sessions: SessionRepository,
    private val settings: SettingsRepository,
    private val rest: RestTimer,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val storage = context.getSharedPreferences("exercise_countdown", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val current = MutableStateFlow(load())
    val countdown = current.asStateFlow()
    private val configuration = MutableStateFlow(
        if (storage.contains(AUTOMATIC_REST)) storage.getBoolean(AUTOMATIC_REST, false) else current.value?.automaticRest,
    )
    val automaticRest = configuration.asStateFlow()

    suspend fun configure(automaticRest: Boolean) = mutex.withLock { saveConfiguration(automaticRest) }

    suspend fun start(sessionId: UUID, setId: UUID, automaticRest: Boolean? = null) = mutex.withLock {
        val session = sessions.getSession(sessionId) ?: return@withLock
        val goal = session.pendingTimedSet(setId) ?: return@withLock
        val previous = current.value
        if (previous != null && previous.sessionId == sessionId && session.pendingTimedSet(previous.setId) != null) return@withLock
        val configuredRest = automaticRest ?: configuration.value ?: return@withLock
        if (previous != null) clear()
        if (automaticRest != null || !storage.contains(AUTOMATIC_REST)) saveConfiguration(configuredRest)
        if (session.restEndsAt != null || session.restExpiredAt != null) sessions.skipRest(sessionId)
        val value = ExerciseCountdown(UUID.randomUUID().toString(), sessionId, setId, clock.instant(), goal, configuredRest)
        save(value)
        schedule(value)
    }

    suspend fun stop(sessionId: UUID) = mutex.withLock {
        if (current.value?.sessionId == sessionId) clear()
    }

    suspend fun finish(sessionId: UUID, setId: UUID) = mutex.withLock {
        val value = current.value?.takeIf { it.sessionId == sessionId && it.setId == setId } ?: return@withLock
        sessions.completeTimedSet(setId, value.elapsedSeconds(clock.instant()).coerceAtLeast(1L).toInt(), startRest = true)
        clear()
        rest.sync(sessions.getSession(sessionId))
    }

    suspend fun reconcile(session: WorkoutSession?) = mutex.withLock {
        val value = current.value ?: return@withLock
        if (session != null && session.id == value.sessionId && session.pendingTimedSet(value.setId) == null) clear()
    }

    suspend fun resume(sessionId: UUID) {
        val value = current.value?.takeIf { it.sessionId == sessionId && !it.reached } ?: return
        if (value.deadline <= clock.instant()) {
            expire(value.token, RestNotifications(context, sessionId, exercise = true))
        } else mutex.withLock {
            if (current.value == value) schedule(value)
        }
    }

    suspend fun expire(token: String?, output: RestAlertOutput) {
        val alert = mutex.withLock {
            val value = current.value?.takeIf { it.token == token && !it.reached } ?: return@withLock false
            val now = clock.instant()
            if (now < value.deadline) return@withLock false
            val session = sessions.getSession(value.sessionId)
            if (session?.pendingTimedSet(value.setId) == null) {
                clear()
                return@withLock false
            }
            val onTime = now <= value.deadline.plusSeconds(120)
            if (value.automaticRest) {
                val completed = sessions.completeTimedSet(value.setId, value.goalSeconds, startRest = onTime)
                clear()
                if (!completed) return@withLock false
                rest.sync(sessions.getSession(value.sessionId))
            } else {
                save(value.copy(reached = true))
                alarms.cancel(alarmIntent())
            }
            onTime
        }
        if (alert) output.play(settings.settings.first().copy(restTimerEnabled = true))
    }

    private val alarms get() = context.getSystemService(AlarmManager::class.java)

    private fun schedule(value: ExerciseCountdown) {
        val source = Intent(context, RestAlarmReceiver::class.java).setAction(ACTION)
            .putExtra(EXTRA_TOKEN, value.token)
            .putExtra(AndroidRestTimer.EXTRA_SESSION, value.sessionId.toString())
            .putExtra(AndroidRestTimer.EXTRA_DEADLINE, value.deadline.toEpochMilli())
        val alarm = alarmIntent(source)
        val at = value.deadline.toEpochMilli()
        try {
            if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
                alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, WorkoutNotificationIntent.pending(context, value.sessionId)), alarm)
            } else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm)
        } catch (_: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm)
        }
        RestPlaybackService.start(context, source, RestPlaybackService.ACTION_EXERCISE_COUNTDOWN)
    }

    private fun alarmIntent(source: Intent? = null): PendingIntent = PendingIntent.getBroadcast(
        context, 11, source ?: Intent(context, RestAlarmReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_IMMUTABLE or (if (source != null) PendingIntent.FLAG_UPDATE_CURRENT else 0),
    )

    private fun clear() {
        save(null)
        alarms.cancel(alarmIntent())
        RestPlaybackService.cancelExercise(context)
    }

    private fun save(value: ExerciseCountdown?) {
        storage.edit(commit = true) {
            if (value == null) remove("active")
            else putString("active", listOf(value.token, value.sessionId, value.setId, value.startedAt.toEpochMilli(),
                value.goalSeconds, value.automaticRest, value.reached).joinToString("|"))
        }
        current.value = value
    }

    private fun saveConfiguration(automaticRest: Boolean) {
        check(storage.edit().putBoolean(AUTOMATIC_REST, automaticRest).commit())
        configuration.value = automaticRest
    }

    private fun load() = storage.getString("active", null)?.split('|')?.let { v ->
        runCatching {
            ExerciseCountdown(v[0], UUID.fromString(v[1]), UUID.fromString(v[2]), Instant.ofEpochMilli(v[3].toLong()),
                v[4].toInt(), v[5].toBooleanStrict(), v[6].toBooleanStrict())
        }.getOrNull()
    }

    private fun WorkoutSession.pendingTimedSet(setId: UUID): Int? = if (finishedAt == null) {
        exercises.firstNotNullOfOrNull { exercise ->
            exercise.sets.firstOrNull { it.id == setId && (it.status == SetStatus.PENDING || it.status == SetStatus.ACTIVE) }
                ?.prescriptionSnapshot?.minDurationSeconds
        }
    } else null

    companion object {
        const val ACTION = "br.com.treino.EXERCISE_GOAL"
        const val EXTRA_TOKEN = "exercise_timer_token"
        private const val AUTOMATIC_REST = "automatic_rest"
    }
}
