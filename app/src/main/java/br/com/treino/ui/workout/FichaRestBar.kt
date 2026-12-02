package br.com.treino.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.treino.R
import br.com.treino.domain.model.WorkoutSession
import br.com.treino.domain.usecase.remainingRestSeconds
import br.com.treino.ui.components.*
import br.com.treino.ui.theme.*
import java.time.Duration

@Composable
internal fun FichaRestBar(session: WorkoutSession?, state: WorkoutUiState, done: Int, total: Int,
    onAdjust: (Int) -> Unit, onSkip: () -> Unit, onNext: (() -> Unit)?, onFinish: () -> Unit) {
    val decreaseDescription=stringResource(R.string.rest_decrease_15)
    val increaseDescription=stringResource(R.string.rest_increase_15)
    val deadline = session?.restEndsAt?.takeIf { state.settings.restTimerEnabled }
    val expired = session?.restExpiredAt?.takeIf { state.settings.restTimerEnabled }
    val running = deadline != null || expired != null
    val remaining = remainingRestSeconds(deadline, state.now)
    val time = if (expired != null) "+" + formatWorkoutTime(Duration.between(expired, state.now).seconds.coerceAtLeast(0)) else formatWorkoutTime(remaining)
    val color = if (running) MaterialTheme.training.rest else MaterialTheme.colorScheme.onSurface
    val fontScale = LocalDensity.current.fontScale
    val label = stringResource(if (expired != null) R.string.ficha_rest_over else R.string.rest_timer)
    val milestone = when { expired != null -> label; remaining == 30L || remaining == 10L -> "$remaining ${stringResource(R.string.unit_seconds)}"; else -> null }
    val panelColor = if (running) MaterialTheme.training.restContainer else MaterialTheme.colorScheme.surfaceContainer
    Column(Modifier.fillMaxWidth().testTag("rest_bar")
        .then(if (running) Modifier.padding(horizontal = 12.dp, vertical = 6.dp).clip(TreinoShape.action) else Modifier)
        .background(panelColor)) {
        val prescribed = session?.exercises?.filter { e -> e.sets.any { it.completedAt != null } }?.maxByOrNull { e -> e.sets.mapNotNull { it.completedAt }.max() }?.restSecondsSnapshot?.coerceAtLeast(1) ?: 60
        if (deadline != null) LinearProgressIndicator(progress = { (1f - remaining.toFloat() / prescribed).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(3.dp), color = color, trackColor = panelColor, gapSize = 0.dp, drawStopIndicator = {})
        else if (!running) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (!running) Row(Modifier.fillMaxWidth().heightIn(min = 61.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(pluralStringResource(R.plurals.ficha_working_progress, total, done, total), Modifier.weight(1f), style = TreinoType.compactNumber)
            FilledTonalButton(onClick = onNext ?: onFinish, enabled = session != null && !state.finishing,
                modifier = Modifier.heightIn(min = 48.dp), shape = TreinoShape.action) {
                Text(stringResource(if (onNext != null) R.string.ficha_next_set else R.string.finish_workout))
                if (onNext != null) { Spacer(Modifier.width(4.dp)); FichaIcon(R.drawable.ficha_arrow_forward, null) }
            }
        } else {
            val timer: @Composable RowScope.() -> Unit = {
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = color,
                        modifier = Modifier.semantics { if (milestone != null) { liveRegion = LiveRegionMode.Polite; stateDescription = milestone } })
                    Text(time, style = TreinoType.timer.copy(fontSize = 28.sp), color = color, maxLines = 1)
                }
            }
            val actions: @Composable RowScope.() -> Unit = {
                val colors = ButtonDefaults.textButtonColors(contentColor = if (deadline != null) MaterialTheme.training.onRestContainer else color)
                if (deadline != null) {
                    val stepPadding = PaddingValues(horizontal = 8.dp)
                    TextButton(onClick = { onAdjust(-15) }, enabled = !state.finishing, colors = colors, contentPadding = stepPadding,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = decreaseDescription }) {
                        Text(stringResource(R.string.rest_minus), style = TreinoType.compactNumber)
                    }
                    TextButton(onClick = { onAdjust(15) }, enabled = !state.finishing, colors = colors, contentPadding = stepPadding,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = increaseDescription }) {
                        Text(stringResource(R.string.rest_plus), style = TreinoType.compactNumber)
                    }
                }
                OutlinedButton(onClick = onSkip, enabled = !state.finishing, shape = TreinoShape.action, contentPadding = PaddingValues(horizontal = 12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = if (deadline != null) MaterialTheme.training.onRestContainer else color),
                    modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(if (expired != null) R.string.rest_stop else R.string.skip_rest)) }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                val minimumWidth = if (time.length > 5) 352.dp else 280.dp
                if (fontScale > 1.3f || maxWidth < minimumWidth) {
                    Column {
                        Row(Modifier.fillMaxWidth(), content = timer)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End), content = actions)
                    }
                } else Row(Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { timer(); actions() }
            }
        }
    }
}
