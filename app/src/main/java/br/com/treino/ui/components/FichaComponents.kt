package br.com.treino.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import br.com.treino.ui.theme.*

@Composable
fun FichaIcon(@DrawableRes drawable: Int, description: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    Icon(painterResource(drawable), description, modifier.size(24.dp), tint = tint)
}

@Composable
fun FichaTag(text: String, modifier: Modifier = Modifier, temporary: Boolean = false, icon: Int? = null) {
    val color = if (temporary) MaterialTheme.training.attention else MaterialTheme.colorScheme.onSurfaceVariant
    val container = if (temporary) MaterialTheme.training.attentionContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    Row(modifier.background(container, RoundedCornerShape(4.dp)).drawBehind {
        if (temporary) drawRoundRect(color, cornerRadius = CornerRadius(4.dp.toPx()),
            style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
    }.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (icon != null) FichaIcon(icon, null, Modifier.size(16.dp), color)
        Text(text, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
fun FichaNotice(text: String, modifier: Modifier = Modifier, error: Boolean = false, action: (@Composable () -> Unit)? = null) {
    val color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.training.attention
    val container = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.training.attentionContainer
    Surface(modifier.fillMaxWidth(), color = container, shape = TreinoShape.field) {
        Column(Modifier.padding(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FichaIcon(if (error) br.com.treino.R.drawable.ficha_error else br.com.treino.R.drawable.ficha_warning, null, tint = color)
                Text(text, Modifier.weight(1f), color = color, style = MaterialTheme.typography.bodyMedium)
            }
            action?.invoke()
        }
    }
}
