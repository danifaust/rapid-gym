package br.com.treino.ui.workout

import br.com.treino.ui.components.TreinoButton as Button

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import br.com.treino.AppContainer
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.*
import br.com.treino.ui.components.*
import br.com.treino.ui.theme.*
import br.com.treino.ui.guides.*
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.launch

@Composable
fun WorkoutScreen(container: AppContainer, id: UUID, onBack: () -> Unit, onFinished: () -> Unit,
    onExerciseHistory: (UUID) -> Unit, onDiscarded: () -> Unit = onFinished) {
    val vm: WorkoutViewModel = viewModel(factory = simpleViewModelFactory {
        WorkoutViewModel(id, container.sessions, container.settings, container.restTimer, container.workoutWrites,
            exerciseTimer = container.exerciseTimer, onWorkoutSaved = container.automaticBackups::afterWorkout,
            onWorkoutInteraction = { container.workoutIdle.interactionFor(id) })
    })
    val choices by remember(container.exercises) { container.exercises.observeExercises() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val state by vm.state.collectAsStateWithLifecycle()
    val notifications = br.com.treino.ui.settings.rememberRestNotificationAccess(state.settings)
    val context=androidx.compose.ui.platform.LocalContext.current
    var exact by remember { mutableStateOf(container.restTimer.exactAlarmsAllowed()) }
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer=LifecycleEventObserver { _,event -> if(event==Lifecycle.Event.ON_RESUME) exact=container.restTimer.exactAlarmsAllowed() }
        lifecycle.addObserver(observer);onDispose { lifecycle.removeObserver(observer) }
    }
    val countdownRunning = state.exerciseCountdown?.reached == false ||
        (state.settings.restTimerEnabled && state.session?.restEndsAt != null)
    val idleWarning by container.workoutIdle.warning.collectAsStateWithLifecycle()
    var showAlerts by rememberSaveable { mutableStateOf(false) }
    val needsAlerts = !exact || !notifications.allowed
    LaunchedEffect(needsAlerts) { if (!needsAlerts) showAlerts = false }
    WorkoutContent(vm, onBack, onFinished, onExerciseHistory, choices, onDiscarded,
        onConfigureAlerts = if ((countdownRunning || state.session?.let { it.finishedAt == null } == true) && needsAlerts) { { showAlerts = true } } else null)
    if (idleWarning == id && state.session?.finishedAt == null) {
        val keepWorkout = { container.workoutIdle.interactionFor(id) }
        AlertDialog(onDismissRequest = keepWorkout,
            title = { Text(stringResource(R.string.workout_idle_title)) },
            text = { Text(stringResource(R.string.workout_idle_warning)) },
            confirmButton = { TextButton(onClick = keepWorkout) { Text(stringResource(R.string.workout_idle_continue)) } })
    } else if (showAlerts && needsAlerts) {
        WorkoutAlertPermissionsDialog(
            needsExact = !exact,
            needsNotifications = !notifications.allowed,
            onExact = { br.com.treino.ui.settings.requestRestExactAccess(context) },
            onNotifications = notifications.request,
            onDismiss = { showAlerts = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun WorkoutContent(vm: WorkoutViewModel, onBack: () -> Unit, onFinished: () -> Unit,
    onExerciseHistory: (UUID) -> Unit = {}, exerciseChoices: List<Exercise> = emptyList(), onDiscarded: () -> Unit = onFinished,
    onConfigureAlerts: (() -> Unit)? = null,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, vm) {
        val observer = LifecycleEventObserver { _, _ -> vm.setVisible(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
        lifecycle.addObserver(observer); vm.setVisible(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        onDispose { lifecycle.removeObserver(observer); vm.setVisible(false) }
    }
    val session = state.session
    val exerciseClock = state.exerciseCountdown
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val view = androidx.compose.ui.platform.LocalView.current
    val closeEditor = { vm.clearFocus(); focusManager.clearFocus(force = true); keyboard?.hide(); Unit }
    val showFinish = { closeEditor(); vm.showFinish() }
    val focusWorkoutField: (WorkoutFieldKey) -> Unit = { key ->
        if (key.field == WorkoutField.DURATION) closeEditor()
        vm.focus(key)
    }
    var advanceFromSet by rememberSaveable { mutableStateOf<String?>(null) }
    var timerSet by rememberSaveable { mutableStateOf<String?>(null) }
    var showTimerSettings by rememberSaveable { mutableStateOf(false) }
    var startTimerSet by rememberSaveable { mutableStateOf<String?>(null) }
    var automaticRest by rememberSaveable { mutableStateOf(false) }
    fun openTimerSettings(startAfterSave: UUID? = null) {
        closeEditor()
        startTimerSet = startAfterSave?.toString()
        automaticRest = state.exerciseTimerAutomaticRest ?: false
        showTimerSettings = true
    }
    LaunchedEffect(exerciseClock, session?.exercises) {
        if (exerciseClock != null) timerSet = exerciseClock.setId.toString()
        else if (session?.exercises?.any { exercise -> exercise.sets.any {
            it.id.toString() == timerSet && it.status == SetStatus.COMPLETED
        } } == true) {
            advanceFromSet = timerSet
            timerSet = null
        }
    }
    val completeSet: (UUID) -> Unit = { setId ->
        val set = state.session?.exercises?.flatMap { it.sets }?.firstOrNull { it.id == setId }
        if (set?.status == SetStatus.COMPLETED) { closeEditor(); vm.uncomplete(setId) }
        else if (vm.complete(setId)) {
            closeEditor()
            advanceFromSet = setId.toString()
            view.performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 30) android.view.HapticFeedbackConstants.CONFIRM else android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }
    LaunchedEffect(session?.finishedAt, state.discarded) { if (state.discarded) onDiscarded() else if (session?.finishedAt != null) onFinished() }
    val imeVisible = WindowInsets.isImeVisible
    androidx.activity.compose.BackHandler(state.focused != null && !imeVisible) { closeEditor() }
    var actionDialog by remember { mutableStateOf<WorkoutDialog?>(null) }
    var menuExercise by remember { mutableStateOf<UUID?>(null) }
    val guides = rememberExerciseGuides()
    var guideSessionId by rememberSaveable { mutableStateOf<String?>(null) }
    var addExerciseSheet by rememberSaveable { mutableStateOf(false) }
    var orderSheet by rememberSaveable {mutableStateOf(false)}
    var orderInitialId by rememberSaveable {mutableStateOf<String?>(null)}
    var workoutMenu by remember {mutableStateOf(false)}
    var orderScrollTarget by rememberSaveable {mutableStateOf<String?>(null)}
    var orderScrollIds by rememberSaveable {mutableStateOf(emptyList<String>())}
    LaunchedEffect(state.addedExerciseId) { if(state.addedExerciseId!=null) addExerciseSheet=false }
    val summary = session?.let { summarizeWorkout(it, state.now) }
    val workingTotal = session?.exercises?.sumOf { e -> e.sets.count { it.setType == SetType.WORKING } } ?: 0
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(orderScrollTarget,session?.exercises?.map {it.id}) {
        val target=orderScrollTarget
        if(target!=null && session?.exercises?.map {it.id.toString()}==orderScrollIds) {
            val index=session.exercises.takeWhile {it.id.toString()!=target}.sumOf {3+it.sets.size}
            // Apply against the new composition, without retaining an old keyed viewport anchor.
            listState.requestScrollToItem(index)
            orderScrollTarget=null
        }
    }
    fun setListIndex(setId: UUID): Int? {
        var index = 0
        for (exercise in session?.exercises.orEmpty()) {
            val offset = exercise.sets.indexOfFirst { it.id == setId }
            if (offset >= 0) return index + 2 + offset
            index += 3 + exercise.sets.size
        }
        return null
    }
    fun exerciseListIndex(exerciseId: UUID): Int =
        session?.exercises.orEmpty().takeWhile { it.id != exerciseId }.sumOf { 3 + it.sets.size }

    val latestCompletedExercise = remember(session?.exercises) {
        session?.exercises.orEmpty().asReversed().maxByOrNull { exercise ->
            exercise.sets.mapNotNull { it.completedAt }.maxOrNull() ?: java.time.Instant.MIN
        }?.takeIf { exercise -> exercise.sets.any { it.completedAt != null } }
    }
    val nextExercise = session?.nextPendingExercise(latestCompletedExercise?.id)
    val nextSet = nextExercise?.sets?.firstOrNull { it.isPendingInWorkout() }
    var positioned by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(session?.id) {
        if (session != null && !positioned) {
            (nextExercise ?: latestCompletedExercise)?.let { listState.requestScrollToItem(exerciseListIndex(it.id)) }
            positioned = true
        }
    }
    LaunchedEffect(advanceFromSet, session?.exercises, state.pendingWrites, state.error) {
        val setId = advanceFromSet ?: return@LaunchedEffect
        val exercise = session?.exercises?.firstOrNull { block -> block.sets.any { it.id.toString() == setId } }
        val completed = exercise?.sets?.any { it.id.toString() == setId && it.status == SetStatus.COMPLETED } == true
        if (completed) {
            val next = session?.nextPendingExercise(exercise?.id, wrap = false)
            if (next != null && next.id != exercise?.id) {
                val index = exerciseListIndex(next.id)
                if (android.animation.ValueAnimator.areAnimatorsEnabled()) listState.animateScrollToItem(index)
                else listState.scrollToItem(index)
            }
            advanceFromSet = null
        } else if (state.pendingWrites == 0 && (exercise == null || state.error != null)) {
            advanceFromSet = null
        }
    }
    val durationFocus = state.focused?.takeIf { it.field == WorkoutField.DURATION }
    LaunchedEffect(durationFocus) {
        // Keep the selected set visible when opening the taller duration editor.
        durationFocus?.setId?.let(::setListIndex)?.let { listState.requestScrollToItem(it) }
    }
    val goToSet: (SetLog) -> Unit = go@{ set ->
        val index = setListIndex(set.id) ?: return@go
        scope.launch {
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) listState.animateScrollToItem(index) else listState.scrollToItem(index)
            vm.requestFocus(WorkoutFieldKey(set.id, if (set.prescriptionSnapshot.minDurationSeconds == null) WorkoutField.WEIGHT else WorkoutField.DURATION))
        }
    }
    val snackbar = remember { SnackbarHostState() }
    val errorMessage = state.error?.let { stringResource(it) }
    LaunchedEffect(errorMessage) { if (errorMessage != null) { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(errorMessage) } }
    val undoText = stringResource(R.string.ficha_undo)
    val noticeText = state.undo?.message?.let { stringResource(it) }
    val accessibility = androidx.compose.ui.platform.LocalAccessibilityManager.current
    LaunchedEffect(state.undo?.token) {
        val notice = state.undo ?: return@LaunchedEffect
        snackbar.currentSnackbarData?.dismiss()
        val timeout = accessibility?.calculateRecommendedTimeoutMillis(6000, containsIcons = false, containsText = true, containsControls = true) ?: 6000
        val result = kotlinx.coroutines.withTimeoutOrNull(timeout) { snackbar.showSnackbar(noticeText.orEmpty(), undoText, duration = SnackbarDuration.Indefinite) }
        if (result == SnackbarResult.ActionPerformed) vm.undo(notice.token) else vm.dismissUndo(notice.token)
    }
    Scaffold(modifier = Modifier.imePadding(), snackbarHost = { SnackbarHost(snackbar) }, topBar = {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxWidth().statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { closeEditor(); onBack() }) { FichaIcon(R.drawable.ficha_arrow_back, stringResource(R.string.back)) }
                    Column(Modifier.weight(1f)) {
                        Text(session?.workoutNameSnapshot ?: stringResource(R.string.active_workout), style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val saving = state.pendingWrites > 0
                        Box(contentAlignment = Alignment.CenterStart) {
                            Text(stringResource(R.string.ficha_context, formatWorkoutTime(summary?.elapsedSeconds ?: 0),
                                pluralStringResource(R.plurals.ficha_working_progress, workingTotal, summary?.completedSets ?: 0, workingTotal)),
                                modifier = if (saving) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier,
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (saving) Text(stringResource(R.string.saving_workout), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Box {
                        IconButton(onClick={closeEditor();workoutMenu=true},enabled=session!=null && !state.finishing) {
                            FichaIcon(R.drawable.ficha_more_vert,stringResource(R.string.workout_actions))
                        }
                        DropdownMenu(workoutMenu,{workoutMenu=false}) {
                            DropdownMenuItem(text={Text(stringResource(R.string.workout_notes))},onClick={workoutMenu=false;actionDialog=WorkoutDialog(ExerciseAction.NOTES)})
                            DropdownMenuItem(text={Text(stringResource(R.string.workout_reorder))},enabled=(session?.exercises?.size ?:0)>1,
                                onClick={workoutMenu=false;orderInitialId=null;orderSheet=true})
                        }
                    }
                    FilledTonalButton(onClick = showFinish, enabled = session != null && !state.finishing,
                        shape = TreinoShape.action, contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.heightIn(min = 48.dp).padding(end = 8.dp)) {
                        Text(stringResource(R.string.finish_workout))
                    }
                }
                val progress = ((summary?.completedSets ?: 0).toFloat() / workingTotal.coerceAtLeast(1)).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(4.dp).clearAndSetSemantics {},
                    trackColor = MaterialTheme.colorScheme.outlineVariant,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
                if (onConfigureAlerts != null) {
                    TextButton(onClick = { closeEditor(); onConfigureAlerts() },
                        modifier = Modifier.align(Alignment.End).padding(end = 8.dp).testTag("configure_workout_alerts")) {
                        FichaIcon(R.drawable.ficha_warning, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.workout_alerts_configure))
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }, bottomBar = {
        val selected = state.focused?.let { key -> session?.exercises?.firstNotNullOfOrNull { e -> e.sets.firstOrNull { it.id == key.setId }?.let { Triple(key, it, e.exerciseNameSnapshot) } } }
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                if (selected != null) {
                    val (key, set, name) = selected
                    WorkoutAdjustmentBar(key, set, name, state, onAdjust = { vm.adjustAmount(key, it) }, onEditDuration = { vm.edit(key, it) }, onComplete = { completeSet(set.id) },
                        onClose = closeEditor, stepKey = vm.adjustmentKey(key), onStep = { vm.selectStep(key, it) })
                } else if (exerciseClock != null) {
                    ExerciseTimerPanel(exerciseClock, state.now, vm::stopExerciseTimer, { completeSet(exerciseClock.setId) }, state.finishing)
                } else FichaRestBar(session, state, summary?.completedSets ?: 0, workingTotal, vm::adjustRest, vm::skipRest,
                    onNext = nextSet?.let { set -> { goToSet(set) } }, onFinish = showFinish)
            }
        }
    }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize().testTag("active_workout_list"), state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
            session?.exercises?.forEach { exercise ->
                item(key = "header-${exercise.id}") { ExerciseHeader(exercise, state.previous[exercise.id], state.settings.weightUnit,
                    onHistory = { exercise.exerciseId?.let { closeEditor(); onExerciseHistory(it) } },
                    onGuide = { keyboard?.hide(); guideSessionId = exercise.id.toString() },
                    canReplace = exerciseChoices.isNotEmpty() && !exercise.recordedBeforeReplacement && exercise.sets.any { it.status == SetStatus.PENDING || it.status == SetStatus.ACTIVE },
                    canUp = exercise.orderIndex > 0, canDown = exercise.orderIndex < session.exercises.lastIndex, canRemove = session.exercises.size > 1,
                    onAction = { closeEditor(); menuExercise = exercise.id }) }
                item(key = "columns-${exercise.id}") { FichaSetColumns(exercise, state.settings.weightUnit) }
                items(exercise.sets, key = { it.id }) { set ->
                    val canUseTimer = state.exerciseTimerAvailable && set.isPendingInWorkout() && set.prescriptionSnapshot.minDurationSeconds != null
                    WorkoutSetRow(set, exercise.exerciseNameSnapshot, state, focusWorkoutField, vm::edit,
                        onComplete = { completeSet(set.id) }, onRemove = { closeEditor(); vm.removeSet(set.id) }, onDoneEditing = closeEditor,
                        onRequestFocus = vm::requestFocus, active = set.id == nextSet?.id,
                        onStartTimer = if (canUseTimer) { {
                            if (state.exerciseTimerAutomaticRest == null) openTimerSettings(set.id)
                            else { closeEditor(); vm.startExerciseTimer(set.id) }
                        } } else null,
                        onConfigureTimer = if (canUseTimer) { { openTimerSettings() } } else null)
                }
                item(key = "add-${exercise.id}") {
                    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
                        if (!exercise.recordedBeforeReplacement) TextButton(onClick = { vm.addSet(exercise.id) }, enabled = !state.finishing && exercise.sets.size < 100,
                            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp)) {
                            FichaIcon(R.drawable.ficha_add, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.add_set))
                        }
                        Spacer(Modifier.fillMaxWidth().height(8.dp).background(MaterialTheme.colorScheme.background))
                    }
                }
            }
            if(session!=null && exerciseChoices.isNotEmpty()) item(key="add-exercise-today") {
                TreinoOutlinedButton(onClick={closeEditor();addExerciseSheet=true},enabled=!state.finishing,
                    modifier=Modifier.fillMaxWidth().padding(16.dp).testTag("add_today_exercise")) {
                    FichaIcon(R.drawable.ficha_add,null);Spacer(Modifier.width(8.dp));Text(stringResource(R.string.today_add))
                }
            }
            if (state.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
    }
    if (showTimerSettings) {
        val set = startTimerSet?.let { target ->
            session?.exercises?.firstNotNullOfOrNull { it.sets.firstOrNull { row -> row.id.toString() == target && row.isPendingInWorkout() } }
        }
        val goal = set?.prescriptionSnapshot?.minDurationSeconds
        ExerciseTimerSettingsDialog(goal, automaticRest, { automaticRest = it }, { showTimerSettings = false }) {
            showTimerSettings = false
            if (set == null) vm.configureExerciseTimer(automaticRest)
            else vm.startExerciseTimer(set.id, automaticRest)
        }
    }
    menuExercise?.let { id -> session?.exercises?.firstOrNull { it.id == id }?.let { e ->
        ModalBottomSheet(onDismissRequest = { menuExercise = null }, containerColor = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Text(e.exerciseNameSnapshot, style = MaterialTheme.typography.titleLarge)
                val options = listOf(Triple(ExerciseAction.NOTES, R.string.notes, true), Triple(ExerciseAction.REPLACE, R.string.replace_exercise,
                    exerciseChoices.isNotEmpty() && !e.recordedBeforeReplacement && e.sets.any { it.status == SetStatus.PENDING || it.status == SetStatus.ACTIVE }),
                    Triple(ExerciseAction.REORDER, R.string.workout_reorder, session.exercises.size>1),
                    Triple(ExerciseAction.REMOVE, R.string.remove_session_exercise, session.exercises.size > 1))
                TextButton(onClick = { menuExercise = null; e.exerciseId?.let(onExerciseHistory) }, enabled = e.exerciseId != null, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    FichaIcon(R.drawable.ficha_history, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.history))
                }
                TextButton(onClick = { menuExercise = null; guideSessionId = e.id.toString() }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    FichaIcon(R.drawable.ficha_guide, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.guide_how_to))
                }
                options.forEach { (action, label, enabled) ->
                    if (action == ExerciseAction.REMOVE) HorizontalDivider()
                    TextButton(onClick = {
                        menuExercise = null
                        when(action) {
                            ExerciseAction.REORDER->{orderInitialId=e.id.toString();orderSheet=true}
                            ExerciseAction.UP->vm.move(e.id,e.orderIndex-1)
                            ExerciseAction.DOWN->vm.move(e.id,e.orderIndex+1)
                            else->actionDialog=WorkoutDialog(action,e.id)
                        }
                    }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = if (action == ExerciseAction.REMOVE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)) {
                        Text(stringResource(label), Modifier.fillMaxWidth())
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    } }
    if(addExerciseSheet && session!=null) AddTodayExerciseSheet(exerciseChoices,session.workoutTemplateId!=null,state.pendingWrites>0,
        state.error,onSave=vm::addExercise,onDismiss={addExerciseSheet=false})
    if(orderSheet && session!=null) WorkoutOrderSheet(session,state.pendingWrites>0,state.orderSavedToken,state.error,
        onSave=vm::reorder,onDismiss={orderSheet=false},onApplied={ids,anchor->
            orderSheet=false
            orderScrollIds=ids.map {it.toString()}
            orderScrollTarget=anchor?.toString()
        },initialId=orderInitialId?.let(UUID::fromString))
    guideSessionId?.let { id -> session?.exercises?.firstOrNull { it.id.toString() == id }?.let { e ->
        ExerciseGuideDialog(e.exerciseNameSnapshot, e.exerciseId?.let(guides::get), e.equipmentSnapshot, e.notes, onDismiss = { guideSessionId = null })
    } }
    WorkoutActionDialogs(actionDialog, session, exerciseChoices, onDismiss = { actionDialog = null },
        onNotes = { exerciseId, notes -> if (exerciseId == null) vm.sessionNotes(notes) else vm.exerciseNotes(exerciseId, notes) }, onReplace = vm::replace, onRemove = vm::removeExercise)
    if (state.finishSheet && session != null && summary != null) {
        FinishWorkoutSheet(
            session, summary, workingTotal, state,
            onDismiss = vm::hideFinish,
            onSave = vm::finish,
            onNotes = vm::sessionNotes,
            onReview = { set -> vm.hideFinish(); goToSet(set) },
            onDiscard = vm::discard,
        )
    }
}

@Composable
private fun WorkoutAlertPermissionsDialog(needsExact: Boolean, needsNotifications: Boolean,
    onExact: () -> Unit, onNotifications: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.workout_alerts_configure)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (needsExact) {
                    Text(stringResource(R.string.rest_workout_exact_hint))
                    TreinoOutlinedButton(onExact, Modifier.fillMaxWidth()) { Text(stringResource(R.string.rest_alert_exact_action)) }
                }
                if (needsNotifications) {
                    Text(stringResource(R.string.rest_notifications_hint))
                    TreinoOutlinedButton(onNotifications, Modifier.fillMaxWidth()) { Text(stringResource(R.string.rest_notifications_action)) }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.rest_return_to_workout)) } },
    )
}

private fun SetLog.isPendingInWorkout() = status == SetStatus.PENDING || status == SetStatus.ACTIVE

private fun WorkoutSession.nextPendingExercise(from: UUID?, wrap: Boolean = true): ExerciseSession? {
    val index = exercises.indexOfFirst { it.id == from }.coerceAtLeast(0)
    fun ExerciseSession.hasPending() = sets.any { it.isPendingInWorkout() }
    return exercises.drop(index).firstOrNull { it.hasPending() }
        ?: (if (wrap) exercises.take(index).firstOrNull { it.hasPending() } else null)
}

@Composable
private fun FichaSetColumns(exercise: ExerciseSession, unit: WeightUnit) {
    if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.6f || exercise.sets.map { it.prescriptionSnapshot.minDurationSeconds != null }.distinct().size > 1) {
        Text(if (exercise.sets.firstOrNull()?.prescriptionSnapshot?.minDurationSeconds != null) stringResource(R.string.ficha_column_duration)
            else stringResource(R.string.ficha_accessible_columns, weightUnitLabel(unit)),
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelSmall)
        return
    }
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.ficha_column_set), Modifier.width(40.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1)
        if (exercise.sets.firstOrNull()?.prescriptionSnapshot?.minDurationSeconds != null)
            Text(stringResource(R.string.ficha_column_duration), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
        else {
            Text(stringResource(if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f) R.string.ficha_column_weight_unit else R.string.ficha_column_weight, weightUnitLabel(unit)), Modifier.weight(1.15f), style = MaterialTheme.typography.labelSmall)
            Text(stringResource(R.string.ficha_column_reps), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
        }
        Text(stringResource(R.string.ficha_column_done), Modifier.width(56.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

@Composable
internal fun ExerciseHeader(exercise: ExerciseSession, previous: ExerciseSession?, unit: WeightUnit, onHistory: () -> Unit,
    canReplace: Boolean, canUp: Boolean, canDown: Boolean, canRemove: Boolean, onGuide: () -> Unit, onAction: (ExerciseAction) -> Unit) {
    val guide=br.com.treino.ui.guides.rememberExerciseGuides()[exercise.exerciseId]
    val displayName=if(guide!=null && exercise.exerciseNameSnapshot==guide.originalName)guide.name else exercise.exerciseNameSnapshot
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val historyDescription = stringResource(R.string.history_exercise_action, displayName)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(enabled = exercise.exerciseId != null, onClick = onHistory)
                .semantics { heading(); contentDescription = historyDescription }.padding(vertical = 12.dp), verticalAlignment = Alignment.Top) {
                Text(displayName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).testTag("exercise_title_${exercise.id}"))
                if (exercise.exerciseId != null) FichaIcon(R.drawable.ficha_history, null, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onGuide,modifier=Modifier.testTag("exercise_guide_${exercise.id}")) { FichaIcon(R.drawable.ficha_guide, stringResource(R.string.guide_open_named, displayName)) }
            IconButton(onClick = { onAction(ExerciseAction.NOTES) },modifier=Modifier.testTag("exercise_menu_${exercise.id}")) { FichaIcon(R.drawable.ficha_more_vert, stringResource(R.string.exercise_actions, displayName)) }
        }
        if (exercise.isTemporary) FichaTag(stringResource(R.string.ficha_temporary), temporary = true, icon = R.drawable.ficha_swap_horiz)
        if (exercise.recordedBeforeReplacement) FichaTag(stringResource(R.string.ficha_recorded_original), icon = R.drawable.ficha_history)
        val prescribed=exercise.sets.filterNot {it.isAdded}.ifEmpty {exercise.sets}
        val original=prescribed.filter {it.setType==SetType.WORKING}.ifEmpty {prescribed}
        val prescription = original.firstOrNull()?.prescriptionSnapshot
        val common = prescription != null && original.all { it.prescriptionSnapshot == prescription }
        FlowRow(Modifier.fillMaxWidth().testTag("exercise_prescription_${exercise.id}"),
            horizontalArrangement=Arrangement.spacedBy(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            PrescriptionValue(original.size.toString(),pluralStringResource(R.plurals.prescription_set_label,original.size))
            if(common) {
                if (prescription!!.minDurationSeconds != null) Text(
                    formatWorkoutDurationRange(prescription.minDurationSeconds, prescription.maxDurationSeconds!!),
                    style = MaterialTheme.typography.titleSmall,
                )
                else PrescriptionValue(if(prescription.minReps!=null) {
                    if(prescription.minReps==prescription.maxReps) "${prescription.minReps}" else "${prescription.minReps}–${prescription.maxReps}"
                } else "${prescription.targetReps}",stringResource(R.string.prescription_reps))
            } else Text(stringResource(R.string.prescription_per_set),style=MaterialTheme.typography.bodyMedium)
            PrescriptionValue(formatWorkoutTime(exercise.restSecondsSnapshot.toLong()),stringResource(R.string.prescription_rest))
        }
        if (exercise.notes.isNotBlank()) {
            var expanded by remember(exercise.id) { mutableStateOf(false) }
            Row(Modifier.clickable { expanded = !expanded }.heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FichaIcon(R.drawable.ficha_sticky_note_2, null, Modifier.size(20.dp))
                Text(exercise.notes, style = MaterialTheme.typography.bodyMedium, maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
            }
        }

    }
}

@Composable
private fun PrescriptionValue(value:String,label:String) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        Text(value,style=MaterialTheme.typography.titleSmall)
        Text(label,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun weightUnitLabel(unit: WeightUnit) = stringResource(if (unit == WeightUnit.KG) R.string.unit_kg else R.string.unit_lb)

fun formatWorkoutTime(seconds: Long): String = if (seconds >= 3600)
    String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    else String.format(Locale.ROOT, "%d:%02d", seconds.coerceAtLeast(0) / 60, seconds.coerceAtLeast(0) % 60)
