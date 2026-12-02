package br.com.treino.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import br.com.treino.R

/** Drafts stay in their own fields while editing. The caller saves the combined seconds. */
@Composable
internal fun DurationFields(valueInSeconds: String, onChange: (String) -> Unit, label: String, tag: String, onDone: (() -> Unit)? = null) {
    val initialSeconds = valueInSeconds.toIntOrNull()?.coerceAtLeast(0) ?: 0
    var hours by rememberSaveable { mutableStateOf((initialSeconds / 3600).asDurationPart()) }
    var minutes by rememberSaveable { mutableStateOf((initialSeconds / 60 % 60).asDurationPart()) }
    var seconds by rememberSaveable { mutableStateOf((initialSeconds % 60).asDurationPart()) }
    val update = {
        onChange(combineDurationParts(hours, minutes, seconds))
    }
    LaunchedEffect(valueInSeconds) {
        // A step adjustment updates seconds externally. Preserve typed parts when their sum already matches.
        if (combineDurationParts(hours, minutes, seconds) != valueInSeconds) {
            hours = (initialSeconds / 3600).asDurationPart()
            minutes = (initialSeconds / 60 % 60).asDurationPart()
            seconds = (initialSeconds % 60).asDurationPart()
        }
    }
    val imeAction = onDone?.let { ImeAction.Done }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EditorField(hours, { hours = it; update() }, stringResource(R.string.duration_hour_symbol),
                Modifier.weight(1f).testTag("${tag}_hours"), numeric = true,
                imeAction = imeAction, onDone = onDone,
                accessibilityLabel = stringResource(R.string.duration_part_label, label, stringResource(R.string.duration_hours)))
            EditorField(minutes, { minutes = it; update() }, stringResource(R.string.duration_minute_symbol),
                Modifier.weight(1f).testTag("${tag}_minutes"), numeric = true,
                imeAction = imeAction, onDone = onDone,
                accessibilityLabel = stringResource(R.string.duration_part_label, label, stringResource(R.string.duration_minutes)))
            EditorField(seconds, { seconds = it; update() }, stringResource(R.string.unit_seconds),
                Modifier.weight(1f).testTag("${tag}_seconds"), numeric = true,
                imeAction = imeAction, onDone = onDone,
                accessibilityLabel = stringResource(R.string.duration_part_label, label, stringResource(R.string.duration_seconds)))
        }
    }
}

private fun Int.asDurationPart() = takeIf { it != 0 }?.toString().orEmpty()

private fun combineDurationParts(hours: String, minutes: String, seconds: String): String {
    val h = hours.ifBlank { "0" }.toIntOrNull()?.takeIf { it >= 0 } ?: return ""
    val m = minutes.ifBlank { "0" }.toIntOrNull()?.takeIf { it >= 0 } ?: return ""
    val s = seconds.ifBlank { "0" }.toIntOrNull()?.takeIf { it >= 0 } ?: return ""
    return (h * 3600L + m * 60L + s).takeIf { it in 1L..Int.MAX_VALUE.toLong() }?.toString().orEmpty()
}
