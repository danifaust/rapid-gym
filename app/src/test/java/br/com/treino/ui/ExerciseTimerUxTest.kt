package br.com.treino.ui

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.RoomDataMaintenance
import br.com.treino.data.repository.RoomSessionRepository
import br.com.treino.data.timer.TimedExerciseTimer
import br.com.treino.domain.model.WorkoutSession
import br.com.treino.domain.repository.RestTimer
import br.com.treino.domain.usecase.WorkoutCommandQueue
import br.com.treino.importexport.BackupFixture
import br.com.treino.ui.theme.TreinoTheme
import br.com.treino.ui.workout.WorkoutContent
import br.com.treino.ui.workout.WorkoutViewModel
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.assertEquals
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "pt-rBR-w360dp-h800dp")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExerciseTimerUxTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: TreinoDatabase
    private lateinit var vm: WorkoutViewModel
    private lateinit var setId: UUID
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = ViewModelStore()

    @Before fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(context, TreinoDatabase::class.java).build()
        val clock = Clock.fixed(Instant.now(), ZoneOffset.UTC)
        val settings = TestSettings()
        val maintenance = RoomDataMaintenance(db, settings, clock)
        maintenance.restore(maintenance.preview(BackupFixture.document()))
        val sessions = RoomSessionRepository(db, clock, settings)
        val id = sessions.startSession(BackupFixture.id(2))
        setId = sessions.getSession(id)!!.exercises.last().sets.single().id
        val rest = object : RestTimer {
            override fun sync(session: WorkoutSession?) = Unit
            override suspend fun expire(sessionId: UUID, deadline: Instant) = Unit
        }
        vm = WorkoutViewModel(id, sessions, settings, rest, WorkoutCommandQueue(scope), clock,
            exerciseTimer = TimedExerciseTimer(context, sessions, settings, rest, clock)).also { store.put("workout", it) }
    }

    @After fun tearDown() {
        compose.runOnIdle { store.clear() }
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        db.close()
    }

    @Test fun asksOnFirstStartAndReusesTheChoiceUntilExplicitlyEdited() {
        var alertActions = 0
        compose.setContent { TreinoTheme(true) { WorkoutContent(vm, {}, {}, onConfigureAlerts = { alertActions++ }) } }
        await { vm.state.value.session != null }
        compose.onNodeWithTag("configure_workout_alerts").performClick()
        assertEquals(1, alertActions)
        compose.onNodeWithTag("active_workout_list").performScrollToKey(setId)
        val start = compose.onNodeWithTag("start_exercise_timer_$setId")
        val configure = compose.onNodeWithTag("configure_exercise_timer_$setId")
        assertEqualSize(start, configure)

        start.performClick()
        compose.onNodeWithTag("exercise_timer_panel").assertDoesNotExist()
        compose.onNodeWithTag("exercise_timer_automatic_option").assertIsOff().performClick()
        compose.onNodeWithTag("confirm_exercise_timer_settings").performClick()
        await { vm.state.value.exerciseCountdown?.automaticRest == true }
        assertEqualSize(compose.onNodeWithTag("stop_exercise_timer"), compose.onNodeWithTag("finish_exercise_timer"))
        compose.onNodeWithTag("stop_exercise_timer").performClick()
        await { vm.state.value.exerciseCountdown == null }

        start.performClick()
        await { vm.state.value.exerciseCountdown?.automaticRest == true }
        compose.onNodeWithTag("confirm_exercise_timer_settings").assertDoesNotExist()
        compose.onNodeWithTag("stop_exercise_timer").performClick()
        await { vm.state.value.exerciseCountdown == null }

        configure.performClick()
        compose.onNodeWithTag("exercise_timer_automatic_option").assertIsOn().performClick()
        compose.onNodeWithTag("confirm_exercise_timer_settings").performClick()
        await { vm.state.value.exerciseTimerAutomaticRest == false }
        compose.onNodeWithTag("exercise_timer_panel").assertDoesNotExist()
        start.performClick()
        await { vm.state.value.exerciseCountdown?.automaticRest == false }
        compose.onNodeWithTag("confirm_exercise_timer_settings").assertDoesNotExist()
    }

    private fun await(condition: () -> Boolean) = compose.waitUntil(10_000) {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun assertEqualSize(a: SemanticsNodeInteraction, b: SemanticsNodeInteraction) {
        val first = a.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val second = b.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(first.width, second.width, 1f)
        assertEquals(first.height, second.height, 1f)
    }
}
