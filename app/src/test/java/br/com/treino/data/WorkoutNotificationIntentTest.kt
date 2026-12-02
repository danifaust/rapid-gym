package br.com.treino.data

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.timer.*
import br.com.treino.domain.model.WorkoutSession
import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class WorkoutNotificationIntentTest {
    private fun session(finished:Boolean=false)=WorkoutSession(UUID.randomUUID(),null,"A",Instant.EPOCH,if(finished)Instant.EPOCH.plusSeconds(60) else null,"",null,emptyList())
    @Test fun bothColdAndWarmNotificationIntentsCarryTheActiveDestination() {
        val ctx=ApplicationProvider.getApplicationContext<Context>();val active=session()
        val intent=WorkoutNotificationIntent.intent(ctx,active.id)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP!=0)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP!=0)
        val request=WorkoutNotificationIntent.request(intent)!!
        assertEquals(active.id,request.sessionId)
        assertEquals("workout/${active.id}",workoutNotificationRoute(request,listOf(active)))
        val generic=WorkoutNotificationIntent.request(WorkoutNotificationIntent.intent(ctx))!!
        assertEquals("workout/${active.id}",workoutNotificationRoute(generic,listOf(active)))
        assertNotEquals(request.token,WorkoutNotificationIntent.request(intent)!!.token)
        assertNull(WorkoutNotificationIntent.request(Intent(Intent.ACTION_MAIN)))
    }
    @Test fun staleIntentFallsBackToActiveWorkoutOrSavedResult() {
        val done=session(true);val active=session()
        val request=WorkoutOpenRequest(UUID.randomUUID(),done.id)
        assertEquals("workout/${active.id}",workoutNotificationRoute(request,listOf(done,active)))
        assertEquals("history/${done.id}",workoutNotificationRoute(request,listOf(done)))
        assertEquals("home",workoutNotificationRoute(request,emptyList()))
    }
}
