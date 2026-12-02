package br.com.treino.ui.workout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import br.com.treino.R
import br.com.treino.data.timer.ExerciseCountdown
import br.com.treino.domain.usecase.formatWorkoutDuration
import br.com.treino.ui.components.TreinoButton
import br.com.treino.ui.components.TreinoOutlinedButton
import br.com.treino.ui.theme.TreinoType
import java.time.Instant

@Composable
internal fun ExerciseTimerStartDialog(goal: Int, automaticRest: Boolean, onAutomaticRest: (Boolean) -> Unit,
    onDismiss: () -> Unit, onStart: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.exercise_timer_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.exercise_timer_goal, formatWorkoutDuration(goal)))
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(automaticRest, role = Role.Switch, onValueChange = onAutomaticRest),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.exercise_timer_automatic_rest))
                        Text(stringResource(R.string.exercise_timer_automatic_hint), style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(automaticRest, onCheckedChange = null)
                }
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        confirmButton = { TreinoButton(onStart) { Text(stringResource(R.string.exercise_timer_start)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExerciseTimerPanel(countdown: ExerciseCountdown, now: Instant, onStop: () -> Unit, onComplete: () -> Unit,
    finishing: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("exercise_timer_panel"),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(if (countdown.reached) R.string.exercise_timer_goal_reached else R.string.exercise_timer_title),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleSmall)
        val seconds = if (countdown.reached) countdown.elapsedSeconds(now) else countdown.remainingSeconds(now)
        Text(formatWorkoutTime(seconds), style = TreinoType.number)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TreinoOutlinedButton(onStop, enabled = !finishing) { Text(stringResource(R.string.rest_stop)) }
            TreinoButton(onComplete, enabled = !finishing) { Text(stringResource(R.string.exercise_timer_finish)) }
        }
    }
}
