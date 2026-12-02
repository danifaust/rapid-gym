package br.com.treino.data.timer

import android.content.Context
import android.text.format.DateFormat

/** One local diagnostic line, without workout names/results and excluded from workout backups. */
object RestAlertStatus {
    fun record(context: Context, message: Int) {
        context.getSharedPreferences("rest_alert_status", Context.MODE_PRIVATE).edit()
            .putString("message", br.com.treino.ui.localization.AppLocales.wrap(context).getString(message)).putLong("at", System.currentTimeMillis()).apply()
    }
    fun summary(context: Context): String? {
        val prefs = context.getSharedPreferences("rest_alert_status", Context.MODE_PRIVATE)
        val message = prefs.getString("message", null) ?: return null
        return "${DateFormat.format("HH:mm:ss", prefs.getLong("at", 0))} · $message"
    }
}
