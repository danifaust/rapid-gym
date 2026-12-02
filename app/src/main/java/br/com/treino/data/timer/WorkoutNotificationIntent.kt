package br.com.treino.data.timer

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import br.com.treino.MainActivity
import br.com.treino.domain.model.WorkoutSession
import java.util.UUID

/** Explicit, data-distinct intents work for both an existing activity and a cold launch. */
object WorkoutNotificationIntent {
    const val ACTION = "br.com.treino.OPEN_ACTIVE_WORKOUT"
    fun intent(context: Context, sessionId: UUID? = null) = Intent(context, MainActivity::class.java).apply {
        action = ACTION
        data = "treino://workout/${sessionId ?: "active"}".toUri()
        sessionId?.let { putExtra(AndroidRestTimer.EXTRA_SESSION,it.toString()) }
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    fun pending(context: Context, sessionId: UUID? = null): PendingIntent = PendingIntent.getActivity(
        context,7002,intent(context,sessionId),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun request(intent: Intent?): WorkoutOpenRequest? {
        if(intent?.action != ACTION) return null
        val raw=intent.getStringExtra(AndroidRestTimer.EXTRA_SESSION) ?: intent.data?.lastPathSegment
        val id=raw?.takeUnless { it=="active" }?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        return WorkoutOpenRequest(UUID.randomUUID(),id)
    }
}

data class WorkoutOpenRequest(val token: UUID, val sessionId: UUID?)

/** A stale completion may open saved history; an active session always remains resumable. */
fun workoutNotificationRoute(request: WorkoutOpenRequest,sessions: List<WorkoutSession>): String {
    val requested=sessions.firstOrNull { it.id==request.sessionId }
    val active=requested?.takeIf { it.finishedAt==null } ?: sessions.firstOrNull { it.finishedAt==null }
    return active?.let { "workout/${it.id}" } ?: requested?.let { "history/${it.id}" } ?: "home"
}
