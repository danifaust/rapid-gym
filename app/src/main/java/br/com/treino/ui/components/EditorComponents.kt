package br.com.treino.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import br.com.treino.R
import br.com.treino.ui.theme.TreinoShape

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorFrame(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, bottomBar: (@Composable () -> Unit)? = null, content: @Composable (PaddingValues) -> Unit) {
    Scaffold(modifier = Modifier.imePadding(), bottomBar = { bottomBar?.let { Column(Modifier.navigationBarsPadding()) { it() } } }, topBar = { TopAppBar(title = { Text(title) }, navigationIcon = {
        IconButton(onClick = onBack) { FichaIcon(R.drawable.ficha_arrow_back, stringResource(R.string.back)) }
    }, actions = actions) }, content = content)
}

@Composable
fun EditorField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, numeric: Boolean = false,
    singleLine: Boolean = true, imeAction: ImeAction? = null, accessibilityLabel: String = label, onDone: (() -> Unit)? = null) {
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val submit = { focus.clearFocus(); keyboard?.hide(); Unit }
    BasicTextField(value, onChange, modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.semantics { contentDescription = accessibilityLabel },
        singleLine = singleLine, textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text,
            imeAction = imeAction ?: if (singleLine) ImeAction.Next else ImeAction.Default),
        keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Next) }, onSearch = { submit() }, onGo = { submit() },
            onDone = { if (onDone != null) onDone() else submit() }),
        decorationBox = { input ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).background(MaterialTheme.colorScheme.surfaceVariant, TreinoShape.field)
                    .border(if (focused) 2.dp else 1.dp, if (focused) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline, TreinoShape.field)
                    .padding(horizontal = 12.dp, vertical = 14.dp), contentAlignment = Alignment.CenterStart) { input() }
            }
        })
}

@Composable
fun ErrorText(resource: Int?) {
    resource?.let { FichaNotice(stringResource(it), error = true, modifier = Modifier.padding(vertical = 8.dp)) }
}

@Composable
fun ConfirmDialog(title: Int, message: Int, confirm: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(title)) },
        text = { Text(stringResource(message)) },
        icon = { FichaIcon(R.drawable.ficha_warning, null, tint = MaterialTheme.colorScheme.error) },
        confirmButton = { androidx.compose.material3.Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text(stringResource(confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}
