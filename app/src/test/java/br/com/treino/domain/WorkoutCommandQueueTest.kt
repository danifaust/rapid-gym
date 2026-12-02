package br.com.treino.domain

import br.com.treino.domain.usecase.WorkoutCommandQueue
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutCommandQueueTest {
    @Test fun preservesEditCompleteFinishOrderAndContinuesAfterAFailure() = runTest {
        val queue = WorkoutCommandQueue(backgroundScope)
        val actions = mutableListOf<String>()
        val a = queue.submit { delay(5); actions += "edit" }
        val b = queue.submit { actions += "complete"; error("Storage failure") }
        val c = queue.submit { actions += "finish" }
        a.await()
        assertTrue(runCatching { b.await() }.isFailure)
        c.await()
        assertEquals(listOf("edit", "complete", "finish"), actions)
    }
    @Test fun cancellingTheScreenDoesNotCancelSubmittedWork() = runTest {
        val queue = WorkoutCommandQueue(backgroundScope)
        var saved = false
        val write = queue.submit { delay(5); saved = true }
        val screen = launch { write.await() }
        screen.cancelAndJoin()
        write.await()
        assertTrue(saved)
    }
}
