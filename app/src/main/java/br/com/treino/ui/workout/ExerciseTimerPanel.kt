package br.com.treino.ui.workout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import br.com.treino.R
import br.com.treino.data.timer.ExerciseCountdown
import br.com.treino.domain.usecase.formatWorkoutDuration
import br.com.treino.ui.components.TreinoActionButtons
import br.com.treino.ui.theme.TreinoType
import java.time.Instant

@Composable
internal fun ExerciseTimerSettingsDialog(goal: Int?, automaticRest: Boolean, onAutomaticRest: (Boolean) -> Unit,
    onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.exercise_timer_settings)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (goal != null) Text(stringResource(R.string.exercise_timer_goal, formatWorkoutDuration(goal)))
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(automaticRest, role = Role.Switch, onValueChange = onAutomaticRest)
                    .testTag("exercise_timer_automatic_option"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.exercise_timer_automatic_rest))
                        Text(stringResource(R.string.exercise_timer_automatic_hint), style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(automaticRest, onCheckedChange = null)
                }
            }
        },
        confirmButton = {
            TreinoActionButtons(
                primaryText = stringResource(if (goal == null) R.string.save else R.string.exercise_timer_start),
                secondaryText = stringResource(R.string.cancel),
                onPrimary = onConfirm, onSecondary = onDismiss,
                primaryModifier = Modifier.testTag("confirm_exercise_timer_settings"),
            )
        },
    )
}

@Composable
internal fun ExerciseTimerPanel(countdown: ExerciseCountdown, now: Instant, onStop: () -> Unit, onComplete: () -> Unit,
    finishing: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("exercise_timer_panel"),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(if (countdown.reached) R.string.exercise_timer_goal_reached else R.string.exercise_timer_title),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleSmall)
        val seconds = if (countdown.reached) countdown.elapsedSeconds(now) else countdown.remainingSeconds(now)
        Text(formatWorkoutTime(seconds), style = TreinoType.number)
        TreinoActionButtons(
            primaryText = stringResource(R.string.exercise_timer_finish),
            secondaryText = stringResource(R.string.rest_stop),
            onPrimary = onComplete, onSecondary = onStop,
            primaryEnabled = !finishing, secondaryEnabled = !finishing,
            primaryModifier = Modifier.testTag("finish_exercise_timer"),
            secondaryModifier = Modifier.testTag("stop_exercise_timer"),
        )
    }
}

@Composable
internal fun ExerciseTimerActions(start: () -> Unit, configure: () -> Unit, canStart: Boolean, canConfigure: Boolean, tag: String) {
    val settingsLabel = stringResource(R.string.exercise_timer_settings)
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(start, Modifier.weight(1f).fillMaxHeight().testTag("start_exercise_timer_$tag"), enabled = canStart) {
            Text(stringResource(R.string.exercise_timer_open), textAlign = TextAlign.Center)
        }
        TextButton(configure, Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = settingsLabel }
            .testTag("configure_exercise_timer_$tag"), enabled = canConfigure) {
            Text(stringResource(R.string.exercise_timer_configure), textAlign = TextAlign.Center)
        }
    }
}
