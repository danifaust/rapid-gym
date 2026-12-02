package br.com.treino.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import br.com.treino.ui.theme.*

@Composable
fun TreinoButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = TreinoSpace.md, vertical = TreinoSpace.sm),
    content: @Composable RowScope.() -> Unit) {
    Button(onClick = onClick, enabled = enabled, shape = TreinoShape.action,
        modifier = modifier.heightIn(min = TreinoSpace.primaryAction), contentPadding = contentPadding, content = content)
}

@Composable
fun TreinoOutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = TreinoSpace.md, vertical = TreinoSpace.xs),
    content: @Composable RowScope.() -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, shape = TreinoShape.action,
        modifier = modifier.heightIn(min = TreinoSpace.touch), contentPadding = contentPadding, content = content)
}

/** Measure both labels before sizing the pair, so wrapped text never makes just one action taller. */
@Composable
fun TreinoActionButtons(primaryText: String, secondaryText: String, onPrimary: () -> Unit, onSecondary: () -> Unit,
    modifier: Modifier = Modifier, primaryEnabled: Boolean = true, secondaryEnabled: Boolean = true,
    primaryModifier: Modifier = Modifier, secondaryModifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().heightIn(min = TreinoSpace.primaryAction).height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(TreinoSpace.xs), verticalAlignment = Alignment.CenterVertically) {
        TreinoOutlinedButton(onClick = onSecondary, enabled = secondaryEnabled,
            modifier = secondaryModifier.weight(1f).fillMaxHeight()) {
            Text(secondaryText, textAlign = TextAlign.Center)
        }
        TreinoButton(onClick = onPrimary, enabled = primaryEnabled,
            modifier = primaryModifier.weight(1f).fillMaxHeight()) {
            Text(primaryText, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun TreinoSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
