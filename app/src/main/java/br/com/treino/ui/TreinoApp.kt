package br.com.treino.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.*
import br.com.treino.AppContainer
import br.com.treino.R
import br.com.treino.domain.model.AppTheme
import br.com.treino.ui.home.HomeScreen
import br.com.treino.ui.programs.ProgramsScreen
import br.com.treino.ui.programs.ProgramEditorScreen
import br.com.treino.ui.programs.ImportScreen
import br.com.treino.ui.programs.ExportScreen
import br.com.treino.ui.workout.WorkoutScreen
import java.util.UUID
import br.com.treino.ui.exercises.ExercisesScreen
import br.com.treino.ui.history.historyDestinations
import br.com.treino.ui.settings.SettingsRoute
import br.com.treino.ui.data.DataManagementScreen
import br.com.treino.ui.theme.TreinoTheme
import br.com.treino.ui.components.TreinoNavigationBar
import br.com.treino.ui.components.TreinoPageTopBar

private data class Destination(val route: String, val label: Int)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TreinoApp(container: AppContainer, notificationRequest: br.com.treino.data.timer.WorkoutOpenRequest? = null, onNotificationHandled: (UUID) -> Unit = {}) {
    val vm: AppViewModel = viewModel(factory = AppViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    val settingsError by vm.settingsError.collectAsStateWithLifecycle()
    val catalogError by vm.catalogError.collectAsStateWithLifecycle()
    val dark = when (state.settings.theme) {
        AppTheme.SYSTEM -> isSystemInDarkTheme()
        AppTheme.LIGHT -> false
        AppTheme.DARK -> true
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            (view.context as? Activity)?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
    }
    TreinoTheme(darkTheme = dark) {
        var selectedProgram by rememberSaveable { mutableStateOf<String?>(null) }
        var message by remember { mutableStateOf<Int?>(null) }
        val snackbar = remember { SnackbarHostState() }
        val messageText = message?.let { stringResource(it) }
        LaunchedEffect(messageText) { if (messageText != null) { snackbar.showSnackbar(messageText); message = null } }
        val timedWorkoutClosed by container.workoutIdle.timedWorkoutClosed.collectAsStateWithLifecycle()
        val timedClosedMessage = stringResource(R.string.workout_idle_timed_closed)
        LaunchedEffect(timedWorkoutClosed) {
            val id = timedWorkoutClosed ?: return@LaunchedEffect
            snackbar.showSnackbar(timedClosedMessage)
            container.workoutIdle.acknowledgeTimedClosure(id)
        }
        val nav = rememberNavController()
        val entry by nav.currentBackStackEntryAsState()
        val destinations = listOf(
            Destination("home", R.string.home),
            Destination("programs", R.string.programs),
            Destination("exercises", R.string.exercises),
            Destination("history", R.string.history),
            Destination("settings", R.string.settings),
        )
        val current = destinations.firstOrNull { it.route == entry?.destination?.route } ?: destinations.first()
        val mainScreen = entry == null || destinations.any { it.route == entry?.destination?.route }
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            contentWindowInsets = if (mainScreen) ScaffoldDefaults.contentWindowInsets else WindowInsets(0, 0, 0, 0),
            topBar = { if (mainScreen) TreinoPageTopBar(stringResource(current.label)) },
            bottomBar = {
                if (mainScreen) TreinoNavigationBar(current.route) { route ->
                    nav.navigate(route) {
                        popUpTo(nav.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding)) {
                NavHost(nav, startDestination = "home") {
                    composable("home") { HomeScreen(container.programs, container.sessions,
                        onSession = { nav.navigate("workout/$it") },
                        onPrograms = { nav.navigate("programs") },
                        onEdit = { nav.navigate("program/$it") }, onHistory = { nav.navigate("history/$it") }, exercises = container.exercises,
                        selectedProgramId = selectedProgram?.let(UUID::fromString), onProgramSelected = { selectedProgram = it.toString() },
                        onImport = { nav.navigate("import/$it") }, unit = state.settings.weightUnit,
                        onAllHistory = { nav.navigate("history") }, onCreateProgram = { nav.navigate("program/new") }) }
                    composable("workout/{id}") { backStack ->
                        WorkoutScreen(container, UUID.fromString(backStack.arguments?.getString("id")),
                            onBack = { nav.popBackStack() }, onFinished = {
                                nav.navigate("home") { popUpTo(nav.graph.startDestinationId); launchSingleTop = true }
                            }, onExerciseHistory = { nav.navigate("exercise-history/$it") }, onDiscarded = {
                                nav.navigate("home") { popUpTo(nav.graph.startDestinationId); launchSingleTop = true }
                                message = R.string.ficha_discarded
                            })
                    }
                    composable("programs") { ProgramsScreen(state.programs,
                        onCreate = { nav.navigate("program/new") },
                        onEdit = { nav.navigate("program/$it") },
                        onImport = { nav.navigate("import/$it") },
                        onExport = { nav.navigate("export/$it") }, selectedProgramId = selectedProgram?.let(UUID::fromString) ?: state.programs.firstOrNull()?.id) }
                    composable("exercises") { ExercisesScreen(container.exercises) }
                    composable("program/{id}") { backStack ->
                        val id = backStack.arguments?.getString("id")
                        ProgramEditorScreen(container.programs, container.exercises,
                            id = if (id == "new") null else UUID.fromString(id), onDone = { nav.popBackStack() })
                    }
                    composable("import/{example}") { backStack ->
                        ImportScreen(container, backStack.arguments?.getString("example") == "true",
                            onBack = { nav.popBackStack() }, onImported = { id ->
                                nav.navigate("program/$id") { popUpTo("programs") }
                            })
                    }
                    composable("export/{id}") { backStack ->
                        ExportScreen(container, UUID.fromString(backStack.arguments?.getString("id")), onBack = { nav.popBackStack() })
                    }
                    historyDestinations(nav, { state.sessions }, { state.settings.weightUnit }, { state.loading })
                    composable("settings") { SettingsRoute(container, state.settings, settingsError,
                        vm::setVibration, vm::setSound, vm::setWeightUnit, vm::setTheme, onData = { nav.navigate("data") }, onRestTimer = vm::setRestTimer) }
                    composable("data") { DataManagementScreen(container, onBack = { nav.popBackStack() }, onRestored = {
                        vm.refreshCatalog()
                        destinations.forEach { nav.clearBackStack(it.route) }
                        nav.navigate("home") { popUpTo(nav.graph.startDestinationId) { inclusive = true }; launchSingleTop = true }
                    }) }
                }
                LaunchedEffect(notificationRequest?.token,state.loading) {
                    if(notificationRequest!=null && !state.loading) {
                        val route=br.com.treino.data.timer.workoutNotificationRoute(notificationRequest,state.sessions)
                        val currentWorkout = nav.currentBackStackEntry?.takeIf { it.destination.route == "workout/{id}" }
                            ?.arguments?.getString("id")?.let { "workout/$it" }
                        if (route != currentWorkout && !(route.startsWith("workout/") && nav.popBackStack(route, inclusive = false))) {
                            nav.navigate(route) { popUpTo("home"); launchSingleTop = true }
                        }
                        onNotificationHandled(notificationRequest.token)
                    }
                }
                if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (catalogError) Text(stringResource(R.string.catalog_load_error), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
