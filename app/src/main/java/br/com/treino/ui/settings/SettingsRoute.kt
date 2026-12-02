package br.com.treino.ui.settings

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.net.toUri
import br.com.treino.AppContainer
import br.com.treino.R
import br.com.treino.domain.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

@Composable
fun SettingsRoute(container: AppContainer, settings: AppSettings, hasError: Boolean,
    onVibration: (Boolean) -> Unit, onSound: (Boolean) -> Unit, onUnit: (WeightUnit) -> Unit,
    onTheme: (AppTheme) -> Unit, onData: () -> Unit, onRestTimer: (Boolean) -> Unit) {
    val context = LocalContext.current
    val notifications = rememberRestNotificationAccess(settings)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var language by remember { mutableStateOf(br.com.treino.ui.localization.AppLocales.current(context)) }
    var status by remember { mutableStateOf(br.com.treino.data.timer.RestAlertStatus.summary(context)) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) { status = br.com.treino.data.timer.RestAlertStatus.summary(context); delay(1000) }
        }
    }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    var exact by remember { mutableStateOf(container.restTimer.exactAlarmsAllowed()) }
    var battery by remember { mutableStateOf(restBatteryUnrestricted(context)) }
    DisposableEffect(lifecycle, container) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) {
            language=br.com.treino.ui.localization.AppLocales.current(context)
            exact = container.restTimer.exactAlarmsAllowed()
            battery = restBatteryUnrestricted(context)
            container.restTimer.reschedule()
            scope.launch {
                container.restTimer.setEnabled(container.settings.settings.first().restTimerEnabled)
                container.restTimer.sync(container.sessions.observeActiveSession().first())
            }
        } }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    SettingsScreen(settings, hasError, onVibration, onSound, onUnit, onTheme,
        onTestAlert = {
            if (!settings.vibrationEnabled && !settings.timerSoundEnabled) message = R.string.rest_alert_test_disabled
            else scope.launch {
                busy = true
                try {
                    val result = container.restTimer.preview()
                    message = when {
                        result.volumeMuted -> R.string.rest_alert_alarm_muted
                        result.failed -> R.string.rest_alert_test_error
                        else -> R.string.rest_alert_test_ok
                    }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    message = R.string.rest_alert_test_error
                } finally { busy = false }
            }
        }, alertBusy = busy, alertMessage = message, exactAllowed = exact,
        onExact = { requestRestExactAccess(context) }, onData = onData, onRestTimer = onRestTimer, notificationsAllowed = notifications.allowed, onNotifications = notifications.request, onBackgroundTest = { container.restTimer.testInBackground(); status = br.com.treino.data.timer.RestAlertStatus.summary(context) }, alertStatus = status, onPopup = notifications.configurePopup, popupAllowed = notifications.popupAllowed, batteryUnrestricted=battery, onBatteryAccess={requestRestBatteryAccess(context)},
        language=language,onLanguage={value -> language=value;(context as? android.app.Activity)?.let { br.com.treino.ui.localization.AppLocales.select(it,value) }},
        hyperOs=android.os.Build.MANUFACTURER.lowercase() in setOf("xiaomi","poco","redmi"),soundIssue=notifications.soundIssue)
}
