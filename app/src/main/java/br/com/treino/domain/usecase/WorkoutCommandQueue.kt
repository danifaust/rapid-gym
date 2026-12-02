package br.com.treino.domain.usecase

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/** Application-scoped FIFO: leaving a screen does not cancel already submitted writes. */
class WorkoutCommandQueue(scope: CoroutineScope) {
    private val commands = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    init { scope.launch { for (command in commands) command() } }

    fun <T> submit(action: suspend () -> T): Deferred<T> {
        val result = CompletableDeferred<T>()
        check(commands.trySend {
            try { result.complete(action())
            } catch (error: Throwable) {
                result.completeExceptionally(error)
                if (error is CancellationException) throw error
            }
        }.isSuccess)
        return result
    }
}
