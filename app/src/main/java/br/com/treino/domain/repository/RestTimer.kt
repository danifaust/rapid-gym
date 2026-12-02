package br.com.treino.domain.repository

import br.com.treino.domain.model.WorkoutSession
import java.time.Instant
import java.util.UUID

interface RestTimer {
    fun sync(session: WorkoutSession?)
    suspend fun expire(sessionId: UUID, deadline: Instant)
}
