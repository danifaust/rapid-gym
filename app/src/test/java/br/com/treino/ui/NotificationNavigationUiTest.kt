package br.com.treino.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import br.com.treino.TreinoApplication
import br.com.treino.data.timer.*
import br.com.treino.domain.model.SessionExerciseAddition
import br.com.treino.domain.model.SetPrescription
import br.com.treino.importexport.BackupFixture
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=TreinoApplication::class,qualifiers="pt-rBR-w360dp-h891dp")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotificationNavigationUiTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private val app get()=ApplicationProvider.getApplicationContext<TreinoApplication>()
    private fun restore()=runBlocking {
        app.container.maintenance.restore(app.container.maintenance.preview(BackupFixture.document(true)))
    }
    private fun awaitActive() { compose.waitUntil(10000) { Shadows.shadowOf(Looper.getMainLooper()).idle();compose.onAllNodesWithTag("active_workout_list").fetchSemanticsNodes().isNotEmpty() } }
    @Test fun notificationOnColdStartWaitsForLoadedSessionsAndOpensTheActiveWorkout() {
        restore()
        var handled=0
        val request=WorkoutNotificationIntent.request(WorkoutNotificationIntent.intent(app))!!
        compose.setContent { TreinoApp(app.container,request) { handled++ } }
        awaitActive();assertEquals(1,handled)
        val active=runBlocking { app.container.sessions.getSession(BackupFixture.id(19))!! }
        compose.onNodeWithTag("weight_${active.exercises.first().sets.first().id}").assertExists()
    }
    @Test fun anotherNotificationWhileAppIsOpenReturnsToTheSameSavedActiveWorkout() {
        restore();var request by mutableStateOf<WorkoutOpenRequest?>(null);var handled=0
        compose.setContent { TreinoApp(app.container,request) { handled++;request=null } }
        compose.waitForIdle()
        compose.runOnIdle { request=WorkoutNotificationIntent.request(WorkoutNotificationIntent.intent(app,BackupFixture.id(19))) }
        awaitActive();assertEquals(1,handled)
        compose.runOnIdle { request=WorkoutNotificationIntent.request(WorkoutNotificationIntent.intent(app)) }
        awaitActive();compose.waitForIdle();assertEquals(2,handled)
    }

    @Test fun anotherNotificationKeepsTheWorkoutScrollPosition() {
        restore()
        val sessionId = BackupFixture.id(19)
        val target = runBlocking {
            List(10) {
                app.container.sessions.addExercise(sessionId, BackupFixture.id(5),
                    SessionExerciseAddition(1, SetPrescription(minDurationSeconds = 600, maxDurationSeconds = 600), 0), false)
            }[5]
        }
        var request by mutableStateOf(WorkoutOpenRequest(java.util.UUID.randomUUID(), sessionId))
        var handled = 0
        compose.setContent { TreinoApp(app.container, request) { handled++ } }
        awaitActive()
        compose.onNodeWithTag("active_workout_list").performScrollToIndex(6 + 5 * 4)
        val exercise = compose.onNodeWithTag("exercise_title_$target", useUnmergedTree = true)
        exercise.assertIsDisplayed()
        compose.runOnIdle { request = WorkoutOpenRequest(java.util.UUID.randomUUID(), sessionId) }
        compose.waitForIdle()
        assertEquals(2, handled)
        exercise.assertIsDisplayed()
    }
}
