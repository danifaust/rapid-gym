package br.com.treino

import android.os.Bundle
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import br.com.treino.data.timer.WorkoutNotificationIntent
import br.com.treino.data.timer.WorkoutOpenRequest
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import br.com.treino.ui.TreinoApp

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base:android.content.Context) { super.attachBaseContext(br.com.treino.ui.localization.AppLocales.wrap(base)) }
    private var workoutOpenRequest by mutableStateOf<WorkoutOpenRequest?>(null)
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        WorkoutNotificationIntent.request(intent)?.let { workoutOpenRequest=it }
    }
    override fun onResume() {
        super.onResume()
        br.com.treino.data.timer.RestAlertVisibility.resumed = true
        br.com.treino.data.timer.RestNotifications(this).cancel()
        lifecycleScope.launch {
            val container = (application as TreinoApplication).container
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
        workoutOpenRequest=WorkoutNotificationIntent.request(intent)
        setContent { TreinoApp((application as TreinoApplication).container,workoutOpenRequest) { token ->
            if(workoutOpenRequest?.token==token) {
                workoutOpenRequest=null
                intent.action=Intent.ACTION_MAIN
                intent.data=null
                intent.removeExtra(br.com.treino.data.timer.AndroidRestTimer.EXTRA_SESSION)
            }
        } }
    }
}
