package br.com.treino.ui.settings

import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.core.net.toUri

fun restBatteryUnrestricted(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

fun requestRestBatteryAccess(context: Context) {
    val uri="package:${context.packageName}".toUri()
    runCatching { context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,uri)) }
        .onFailure { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,uri)) }
}

fun requestRestExactAccess(context: Context) {
    val uri="package:${context.packageName}".toUri()
    val intent=if(android.os.Build.VERSION.SDK_INT>=31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,uri)
        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,uri)
    runCatching { context.startActivity(intent) }.onFailure { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,uri)) }
}
