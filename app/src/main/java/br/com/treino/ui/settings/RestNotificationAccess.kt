package br.com.treino.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import br.com.treino.data.timer.RestNotifications
import br.com.treino.domain.model.AppSettings

data class RestNotificationAccess(val allowed: Boolean, val request: () -> Unit, val popupAllowed: Boolean, val soundIssue: Int?, val configurePopup: () -> Unit)

@Composable
fun rememberRestNotificationAccess(settings: AppSettings): RestNotificationAccess {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val notifications = remember(context) { RestNotifications(context) }
    var allowed by remember(settings) { mutableStateOf(notifications.bannerAllowed(settings)) }
    var popup by remember(settings) { mutableStateOf(notifications.popupAllowed(settings)) }
    var soundIssue by remember(settings) { mutableStateOf(notifications.soundIssue(settings)) }
    var requested by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = notifications.bannerAllowed(settings)
        popup = notifications.popupAllowed(settings)
        soundIssue=notifications.soundIssue(settings)
    }
    DisposableEffect(lifecycle, settings) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) { allowed = notifications.bannerAllowed(settings); popup = notifications.popupAllowed(settings);soundIssue=notifications.soundIssue(settings) }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val request: () -> Unit = {
        if (Build.VERSION.SDK_INT >= 33 && !requested && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requested = true
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }
    }
    return RestNotificationAccess(allowed, request, popup,soundIssue) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) request()
        else {
            notifications.ensureBannerChannel(settings)
            runCatching { context.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, notifications.channelId(settings))) }
                .onFailure { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
        }
    }

}
