package br.com.treino.ui.history

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import br.com.treino.domain.model.*
import java.util.UUID

internal fun NavGraphBuilder.historyDestinations(nav: NavHostController, sessions: () -> List<WorkoutSession>,
    unit: () -> WeightUnit, loading: () -> Boolean = { false }) {
    // Read observed state inside destination content: the graph builder runs only once.
    composable("history") { HistoryScreen(sessions(), unit(), onOpen = { nav.navigate("history/$it") }, onProgress={nav.navigate("progress")}) }
    composable("progress") { ProgressScreen(sessions(),unit(),onBack={nav.popBackStack()},onWorkout={nav.navigate("history/$it")}) }
    composable("progress/{id}") { entry -> ProgressScreen(sessions(),unit(),UUID.fromString(entry.arguments?.getString("id")),onBack={nav.popBackStack()},onWorkout={nav.navigate("history/$it")}) }
    composable("history/{id}") { entry ->
        val id = UUID.fromString(entry.arguments?.getString("id"))
        WorkoutDetailScreen(sessions().firstOrNull { it.id == id }, unit(), loading(),
            onBack = { nav.popBackStack() }, onExercise = { nav.navigate("exercise-history/$it") })
    }
    composable("exercise-history/{id}") { entry ->
        val id = UUID.fromString(entry.arguments?.getString("id"))
        ExerciseHistoryScreen(id, sessions(), unit(), loading(), onBack = { nav.popBackStack() },
            onWorkout = { nav.navigate("history/$it") { launchSingleTop = true } }, onProgress={nav.navigate("progress/$id")})
    }
}
