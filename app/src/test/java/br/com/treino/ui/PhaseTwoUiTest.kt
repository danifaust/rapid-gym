package br.com.treino.ui

import android.app.Application
import android.os.Looper
import br.com.treino.ui.theme.TreinoTheme as MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import br.com.treino.domain.model.*
import br.com.treino.importexport.AndroidProgramFiles
import br.com.treino.ui.components.ReorderableList
import br.com.treino.ui.exercises.ExercisesScreen
import br.com.treino.ui.programs.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "pt-rBR-w411dp-h891dp")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhaseTwoUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun createsAProgramWorkoutAndThreeSetPrescription() {
        val programs = TestPrograms()
        val exercises = TestExercises(builtInExercises())
        var done = false
        compose.setContent { MaterialTheme { ProgramEditorScreen(programs, exercises, null) { done = true } } }
        compose.onNodeWithTag("program_name").performTextInput("Programa teste")
        compose.onNodeWithTag("add_workout").performScrollTo().performClick()
        compose.onNodeWithTag("workout_name").performTextReplacement("Treino A")
        compose.onNodeWithTag("add_exercise").performScrollTo().performClick()
        compose.onNodeWithText("Pulley Frente Neutra Aberta").assertIsDisplayed().performClick()
        compose.onNodeWithText("3 × 6–10 • descanso 60 s").assertExists()
        compose.onNodeWithTag("save_program").performClick()
        awaitCondition { programs.rows.value.size == 1 && done }
        val program = programs.rows.value.single()
        assertEquals("Programa teste", program.name)
        val workout = program.workouts.single()
        assertEquals("Treino A", workout.name)
        assertEquals(60, workout.exercises.single().restSeconds)
        assertEquals(List(3) { SetPrescription(minReps = 6, maxReps = 10) }, workout.exercises.single().sets.map { it.prescription })
    }

    @Test fun customExerciseCanBeSavedAndFoundByItsAlias() {
        val exercises = TestExercises()
        compose.setContent { MaterialTheme { ExercisesScreen(exercises) } }
        compose.onNodeWithText("Novo exercício").performClick()
        compose.onNodeWithTag("exercise_name").performTextInput("Supino personalizado")
        compose.onNodeWithTag("exercise_aliases").performScrollTo().performTextInput("Bench Press")
        compose.onNodeWithTag("save_exercise").performScrollTo().assertIsDisplayed().performClick()
        awaitCondition { exercises.rows.value.size == 1 }
        compose.onNodeWithTag("exercise_search").performTextInput("bench")
        compose.onNodeWithText("Supino personalizado").assertExists()
        assertEquals("Bench Press", exercises.rows.value.single().aliases.single().alias)
    }

    @Test fun previewNeverWritesUntilTheImportButtonIsTapped() {
        val programs = TestPrograms()
        val exercises = TestExercises()
        val vm = ImportViewModel(programs, exercises, AndroidProgramFiles(ApplicationProvider.getApplicationContext()), false)
        val store = ViewModelStore().apply { put("import", vm) }
        try {
            compose.setContent { MaterialTheme { ImportContent(vm, onBack = {}, onImported = {}) } }
            val json = """{"schema_version":1,"type":"program","program":{"name":"Import test","workouts":[
                {"name":"A","exercises":[{"exercise":{"name":"Custom lift"},"prescription":{"sets":3,"reps":10}}]}]}}"""
            compose.onNodeWithTag("import_json").performTextInput(json)
            compose.onNodeWithTag("preview_import").performScrollTo().performClick()
            awaitCondition { compose.onAllNodesWithTag("confirm_import").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(programs.rows.value.isEmpty())
            assertTrue(exercises.rows.value.isEmpty())
            compose.onNodeWithTag("confirm_import").assertIsDisplayed().assertIsEnabled().performClick()
            awaitCondition { programs.rows.value.size == 1 }
            assertEquals("Custom lift", programs.importedExercises.single().displayName)
        } finally { store.clear() }
    }

    @Test fun longPressDraggingReordersInBothDirections() {
        var order by mutableStateOf(listOf("A", "B", "C"))
        compose.setContent { MaterialTheme {
            ReorderableList(order, key = { it }, title = { it },
                onMove = { from, to -> order = order.toMutableList().apply { add(to, removeAt(from)) } },
                onRemove = {}, onOpen = {}) { Text(it) }
        } }
        fun dragAToB() {
            val from = compose.onNodeWithContentDescription("Arrastar para reordenar: A")
            val to = compose.onNodeWithContentDescription("Arrastar para reordenar: B")
            val delta = to.fetchSemanticsNode().boundsInRoot.center.y - from.fetchSemanticsNode().boundsInRoot.center.y
            from.performTouchInput {
                down(center); advanceEventTime(600); moveBy(Offset(0f, delta)); advanceEventTime(100); up()
            }
        }
        dragAToB()
        compose.runOnIdle { assertEquals(listOf("B", "A", "C"), order) }
        dragAToB()
        compose.runOnIdle { assertEquals(listOf("A", "B", "C"), order) }
    }

    private fun awaitCondition(condition: () -> Boolean) {
        compose.waitUntil(10_000) {
            // Android's main looper is paused in Robolectric; drain real ViewModel continuations too.
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            condition()
        }
    }
}
