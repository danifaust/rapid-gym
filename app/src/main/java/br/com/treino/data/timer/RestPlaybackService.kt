package br.com.treino.data.timer

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.*
import br.com.treino.R
import br.com.treino.TreinoApplication
import br.com.treino.domain.model.AppSettings
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** Owns user-started countdowns while another app is open, then promotes actual audio playback. */
class RestPlaybackService : Service() {
    override fun attachBaseContext(base:Context) { super.attachBaseContext(br.com.treino.ui.localization.AppLocales.wrap(base)) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audio by lazy { AndroidRestAlert(applicationContext) }
    private data class Task(val source: Intent, val deadline: Instant?, val job: Job, var playing: Boolean = false, var delivering: Boolean = false)
    internal var commandHandler: (suspend (Intent, RestAlertOutput) -> Unit)? = null
    internal var alertOutput: RestAlertOutput? = null
    private val tasks = mutableMapOf<String, Task>()
    private var latestStartId = 0
    private var foregroundReady = false

    override fun onCreate() {
        super.onCreate()
        alive = true
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.rest_countdown_channel), NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null, null); enableVibration(false)
            })
        render()
    }

    private fun render() {
        try {
            val pending = tasks.values.filter { !it.playing && !it.delivering && it.deadline != null }.minByOrNull { it.deadline!! }
            val open = WorkoutNotificationIntent.pending(this,pending?.source?.getStringExtra(AndroidRestTimer.EXTRA_SESSION)?.let { runCatching { UUID.fromString(it) }.getOrNull() })
            val notification = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.rapid_gym_notification)
                .setContentTitle(getString(when {
                    pending?.source?.isExerciseTimer() == true -> R.string.exercise_timer_title
                    pending != null -> R.string.rest_countdown_title
                    tasks.values.any { it.source.isExerciseTimer() } -> R.string.exercise_timer_goal_reached
                    else -> R.string.rest_notification_title
                }))
                .setContentText(pending?.deadline?.let { restNotificationTime(it) })
                .setContentIntent(open).setCategory(Notification.CATEGORY_PROGRESS).setOngoing(true).setOnlyAlertOnce(true)
                .apply { pending?.deadline?.let { setWhen(it.toEpochMilli()); setUsesChronometer(true); setChronometerCountDown(true) } }.build()
            var type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            if (Build.VERSION.SDK_INT >= 29 && tasks.values.any { it.playing }) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, notification, type)
            else startForeground(NOTIFICATION_ID, notification)
            foregroundReady = true
        } catch (_: RuntimeException) {
            foregroundReady = false
            RestAlertStatus.record(this, R.string.rest_status_service_blocked)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        if (intent == null) { finishIfEmpty(); return START_NOT_STICKY }
        if (intent.action == ACTION_CANCEL_REST) {
            // consumeRest emits a null deadline before audio completes. Keep that audio alive.
            tasks[REST]?.takeIf { !it.delivering }?.let { tasks.remove(REST); it.job.cancel() }
            finishIfEmpty()
            return START_NOT_STICKY
        }
        if (intent.action == ACTION_CANCEL_EXERCISE) {
            tasks[EXERCISE]?.takeIf { !it.delivering }?.let { tasks.remove(EXERCISE); it.job.cancel() }
            finishIfEmpty()
            return START_NOT_STICKY
        }
        if (intent.action == ACTION_STOP_REST) {
            tasks.filterValues { !it.source.isExerciseTimer() }.keys.forEach { tasks.remove(it)?.job?.cancel() }
            finishIfEmpty()
            return START_NOT_STICKY
        }
        val countdown = intent.action == ACTION_COUNTDOWN || intent.action == ACTION_TEST_COUNTDOWN || intent.action == ACTION_EXERCISE_COUNTDOWN
        val deadline = if (countdown && intent.hasExtra(AndroidRestTimer.EXTRA_DEADLINE)) Instant.ofEpochMilli(intent.getLongExtra(AndroidRestTimer.EXTRA_DEADLINE, 0)) else null
        if (countdown && (deadline == null || !foregroundReady)) { finishIfEmpty(); return START_NOT_STICKY }
        val key = when (intent.action) {
            ACTION_COUNTDOWN -> REST
            ACTION_TEST_COUNTDOWN -> TEST
            ACTION_EXERCISE_COUNTDOWN -> EXERCISE
            else -> "delivery_$startId"
        }
        val existing = tasks[key]
        if (existing != null && countdown && existing.deadline == deadline &&
            listOf(AndroidRestTimer.EXTRA_SESSION, AndroidRestTimer.EXTRA_TEST_TOKEN, TimedExerciseTimer.EXTRA_TOKEN)
                .all { existing.source.getStringExtra(it) == intent.getStringExtra(it) }) return START_REDELIVER_INTENT
        tasks.remove(key)?.job?.cancel()
        lateinit var task: Task
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val remaining = deadline?.let { (it.toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(0) } ?: 0
            // Bounded by the persisted deadline; release on skip/change/disable/destroy as well.
            val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Treino:RestCountdown").apply {
                acquire((remaining + 12_000).coerceIn(12_000, 86_412_000))
            }
            val refresh=if(deadline!=null) launch {
                while(isActive && System.currentTimeMillis()<deadline.toEpochMilli()) { render();delay(1000) }
            } else null
            try {
                if (deadline != null) awaitRestDeadline(deadline)
                task.delivering = true
                withTimeout(if (foregroundReady) 8_000 else 3_000) {
                    val command = Intent(intent).apply {
                        if (action == ACTION_COUNTDOWN) action = ACTION_EXPIRE
                        if (action == ACTION_TEST_COUNTDOWN) action = ACTION_TEST
                        if (action == ACTION_EXERCISE_COUNTDOWN) action = ACTION_EXERCISE_EXPIRE
                    }
                    if (command.action == ACTION_TEST && !RestAlertTests.consume(this@RestPlaybackService, command.getStringExtra(AndroidRestTimer.EXTRA_TEST_TOKEN))) return@withTimeout
                    val sessionId = command.getStringExtra(AndroidRestTimer.EXTRA_SESSION)?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    val notifications = RestNotifications(this@RestPlaybackService, sessionId, exercise = command.isExerciseTimer())
                    val output = object : RestAlertOutput {
                        override suspend fun play(settings: AppSettings): AlertPlayback {
                            if (!foregroundReady) return notifications.play(settings)
                            task.playing = true
                            render() // mediaPlayback is active before requesting audio focus.
                            if (!foregroundReady) return notifications.play(settings)
                            return (alertOutput ?: ServiceCompletionAlert(this@RestPlaybackService, audio, notifications)).play(settings)
                        }
                    }
                    val handler = commandHandler
                    if (handler != null) handler(command, output)
                    else {
                        val container = (application as TreinoApplication).container
                        if (command.isExerciseTimer()) container.exerciseTimer.expire(command.getStringExtra(TimedExerciseTimer.EXTRA_TOKEN), output)
                        else deliverRestPlayback(command, container.sessions, container.settings, container.restTimer, output)
                    }
                }
            } catch (error: Exception) {
                if (error is CancellationException && error !is TimeoutCancellationException) throw error
                RestAlertStatus.record(this@RestPlaybackService, R.string.rest_status_output_failed)
            } finally {
                refresh?.cancel()
                if (wake.isHeld) wake.release()
                if (tasks[key] === task) {
                    tasks.remove(key)
                    finishIfEmpty()
                }
            }
        }
        task = Task(Intent(intent), deadline, job)
        tasks[key] = task
        render()
        job.start()
        return if(countdown) START_REDELIVER_INTENT else START_NOT_STICKY
    }

    private fun finishIfEmpty() {
        if (tasks.isEmpty()) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelfResult(latestStartId) }
        else render()
    }

    override fun onBind(intent: Intent?) = null
    override fun onDestroy() { alive = false; tasks.clear(); scope.cancel(); super.onDestroy() }

    companion object {
        private const val REST = "rest"
        private const val TEST = "test"
        private const val EXERCISE = "exercise"
        @Volatile private var alive = false
        const val ACTION_COUNTDOWN = "br.com.treino.RUN_REST_COUNTDOWN"
        const val ACTION_TEST_COUNTDOWN = "br.com.treino.RUN_TEST_COUNTDOWN"
        const val ACTION_CANCEL_REST = "br.com.treino.CANCEL_REST_COUNTDOWN"
        const val ACTION_EXPIRE = "br.com.treino.PLAY_EXPIRED_REST"
        const val ACTION_PLAY = "br.com.treino.PLAY_ACKNOWLEDGED_REST"
        const val ACTION_TEST = "br.com.treino.TEST_REST_PLAYBACK"
        const val ACTION_EXERCISE_COUNTDOWN = "br.com.treino.RUN_EXERCISE_COUNTDOWN"
        const val ACTION_EXERCISE_EXPIRE = "br.com.treino.PLAY_EXERCISE_GOAL"
        private const val ACTION_CANCEL_EXERCISE = "br.com.treino.CANCEL_EXERCISE_COUNTDOWN"
        private const val ACTION_STOP_REST = "br.com.treino.STOP_REST_PLAYBACK"
        const val CHANNEL = "rest_playback_service_v1"
        const val NOTIFICATION_ID = 7003

        fun start(context: Context, source: Intent, action: String): Boolean = try {
            context.startForegroundService(Intent(source).setClass(context, RestPlaybackService::class.java).setAction(action)) != null
        } catch (_: RuntimeException) {
            RestAlertStatus.record(context, R.string.rest_status_service_blocked)
            false
        }

        fun cancelRest(context: Context) {
            if (alive) runCatching { context.startService(Intent(context, RestPlaybackService::class.java).setAction(ACTION_CANCEL_REST)) }
        }

        fun cancelExercise(context: Context) = cancel(context, ACTION_CANCEL_EXERCISE)
        fun stopRest(context: Context) = cancel(context, ACTION_STOP_REST)

        private fun cancel(context: Context, action: String) {
            if (alive) runCatching { context.startService(Intent(context, RestPlaybackService::class.java).setAction(action)) }
        }
    }
}

private fun Intent.isExerciseTimer() = action == RestPlaybackService.ACTION_EXERCISE_COUNTDOWN ||
    action == RestPlaybackService.ACTION_EXERCISE_EXPIRE

/** Does not depend on a screen ticker or AlarmManager delivery while another app is foreground. */
internal suspend fun awaitRestDeadline(deadline: Instant, clock: java.time.Clock = java.time.Clock.systemUTC()) {
    delay((deadline.toEpochMilli() - clock.millis()).coerceAtLeast(0))
}

/** Same validated command path is used by alarm delivery and the independent background test. */
internal suspend fun deliverRestPlayback(
    intent: Intent?,
    sessions: br.com.treino.domain.repository.SessionRepository,
    settings: br.com.treino.domain.repository.SettingsRepository,
    timer: AndroidRestTimer,
    output: RestAlertOutput,
    clock: java.time.Clock = java.time.Clock.systemUTC(),
) {
    when (intent?.action) {
        RestPlaybackService.ACTION_EXPIRE -> {
            val id = runCatching { UUID.fromString(intent.getStringExtra(AndroidRestTimer.EXTRA_SESSION)) }.getOrNull()
            if (id != null && intent.hasExtra(AndroidRestTimer.EXTRA_DEADLINE)) {
                timer.expireWith(id, Instant.ofEpochMilli(intent.getLongExtra(AndroidRestTimer.EXTRA_DEADLINE, 0)), output, maxDelaySeconds=120)
            }
        }
        RestPlaybackService.ACTION_PLAY -> {
            val session = sessions.observeActiveSession().first()
            val deadline = session?.restExpiredAt
            if (deadline != null && java.time.Duration.between(deadline, clock.instant()).seconds in 0..3) {
                val preferences = settings.settings.first()
                if (preferences.restTimerEnabled) output.play(preferences)
            }
        }
        RestPlaybackService.ACTION_TEST -> {
            val preferences = settings.settings.first()
            if (preferences.restTimerEnabled) output.play(preferences)
        }
    }
}

internal fun restNotificationTime(deadline:Instant,now:Instant=Instant.now()):String {
    val seconds=kotlin.math.ceil((deadline.toEpochMilli()-now.toEpochMilli()).coerceAtLeast(0)/1000.0).toLong()
    return br.com.treino.ui.workout.formatWorkoutTime(seconds)
}
