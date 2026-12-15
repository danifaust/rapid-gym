package br.com.treino

import android.os.Bundle
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import br.com.treino.data.timer.WorkoutNotificationIntent
import br.com.treino.data.timer.WorkoutOpenRequest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import br.com.treino.data.timer.WorkoutIdleMonitor
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import br.com.treino.ui.TreinoApp

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base:android.content.Context) { super.attachBaseContext(br.com.treino.ui.localization.AppLocales.wrap(base)) }
    private val container get() = (application as TreinoApplication).container

    override fun onUserInteraction() {
        super.onUserInteraction()
        container.workoutIdle.interaction()
    }

    private fun handleWorkoutIntent(intent: Intent?) {
        val request = WorkoutNotificationIntent.request(intent) ?: return
        workoutOpenRequest = request
        if (intent?.getBooleanExtra(WorkoutIdleMonitor.EXTRA_CONTINUE, false) == true) {
            request.sessionId?.let(container.workoutIdle::interactionFor)
            intent.removeExtra(WorkoutIdleMonitor.EXTRA_CONTINUE)
        }
    }

    private var workoutOpenRequest by mutableStateOf<WorkoutOpenRequest?>(null)
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWorkoutIntent(intent)
    }
    override fun onResume() {
        super.onResume()
        br.com.treino.data.timer.RestAlertVisibility.resumed = true
        br.com.treino.data.timer.RestNotifications(this).cancel()
        lifecycleScope.launch {
            container.restTimer.setEnabled(container.settings.settings.first().restTimerEnabled)
            container.restTimer.reschedule()
            container.restTimer.sync(container.sessions.observeActiveSession().first())
        }
    }
    override fun onPause() {
        br.com.treino.data.timer.RestAlertVisibility.resumed = false
        super.onPause()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        java.util.Locale.setDefault(resources.configuration.locales[0])
        enableEdgeToEdge()
        handleWorkoutIntent(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    container.workoutIdle.checkTrackedWorkout()
                    delay(5_000)
                }
            }
        }
        setContent {
            TreinoApp(container, workoutOpenRequest) { token ->
                if (workoutOpenRequest?.token == token) {
                    workoutOpenRequest = null
                    intent.action = Intent.ACTION_MAIN
                    intent.data = null
                    intent.removeExtra(br.com.treino.data.timer.AndroidRestTimer.EXTRA_SESSION)
                }
            }
        }
    }
}
