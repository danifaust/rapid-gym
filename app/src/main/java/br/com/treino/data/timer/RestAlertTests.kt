package br.com.treino.data.timer

import android.content.Context
import androidx.core.content.edit
import java.util.UUID

/** A test and its backup alarm share a token, so they can never both play it. */
internal object RestAlertTests {
    @Synchronized fun schedule(context: Context): String = UUID.randomUUID().toString().also { token ->
        context.getSharedPreferences("rest_alert_test", Context.MODE_PRIVATE).edit { putString("token", token) }
    }
    @Synchronized fun consume(context: Context, token: String?): Boolean {
        val prefs = context.getSharedPreferences("rest_alert_test", Context.MODE_PRIVATE)
        if (token == null || prefs.getString("token", null) != token) return false
        prefs.edit { remove("token") }
        return true
    }
    @Synchronized fun clear(context: Context) {
        context.getSharedPreferences("rest_alert_test", Context.MODE_PRIVATE).edit { remove("token") }
    }
}
