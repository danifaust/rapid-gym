package br.com.treino.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import br.com.treino.R
import kotlinx.coroutines.delay

/** Long-press the handle to drag; menu actions expose ordering to accessibility services. */
@Composable
fun <T> ReorderableList(
    items: List<T>, key: (T) -> String, title: (T) -> String,
    onMove: (Int, Int) -> Unit, onRemove: (T) -> Unit, onOpen: (T) -> Unit,
    modifier: Modifier = Modifier, header: @Composable () -> Unit = {}, footer: @Composable () -> Unit = {},
    content: @Composable (T) -> Unit,
) {
    val list = rememberLazyListState()
    var dragged by remember { mutableStateOf<String?>(null) }
    var position by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableIntStateOf(0) }
    var lastMove by remember { mutableLongStateOf(0L) }
    val latestItems by rememberUpdatedState(items)
    val latestMove by rememberUpdatedState(onMove)
    val latestKey by rememberUpdatedState(key)
    val moveAtPosition = {
        val now = System.nanoTime()
        val center = position + height / 2f
        val target = list.layoutInfo.visibleItemsInfo.firstOrNull {
            it.key != dragged && it.key is String && latestItems.any { item -> latestKey(item) == it.key } &&
                center >= it.offset && center <= it.offset + it.size
        }
        val from = latestItems.indexOfFirst { latestKey(it) == dragged }
        val to = latestItems.indexOfFirst { latestKey(it) == target?.key }
        if (from >= 0 && to >= 0 && from != to && now - lastMove > 80_000_000) {
            lastMove = now
            latestMove(from, to)
        }
    }
    LaunchedEffect(dragged) {
        while (dragged != null) {
            val layout = list.layoutInfo
            val scroll = when {
                position < layout.viewportStartOffset + 60 -> -14f
                position + height > layout.viewportEndOffset - 60 -> 14f
                else -> 0f
            }
            if (scroll != 0f) list.scrollBy(scroll)
            moveAtPosition()
            delay(16)
        }
    }
    LazyColumn(state = list, modifier = modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item(key = "header") { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { header() } }
        items(items, key = { key(it) }) { item ->
            val id = key(item)
            val dragging = dragged == id
            var menu by remember(id) { mutableStateOf(false) }
            Column(Modifier.zIndex(if (dragging) 1f else 0f).graphicsLayer {
                translationY = if (dragging) position - (list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }?.offset ?: position.toInt()) else 0f
            }.background(MaterialTheme.colorScheme.surface)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).pointerInput(id) {
                        detectDragGesturesAfterLongPress(onDragStart = {
                            list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }?.let {
                                dragged = id; position = it.offset.toFloat(); height = it.size; lastMove = 0
                            }
                        }, onDragEnd = { dragged = null }, onDragCancel = { dragged = null }) { change, amount ->
                            change.consume()
                            position += amount.y
                            moveAtPosition()
                        }
                    }, contentAlignment = Alignment.Center) {
                        FichaIcon(R.drawable.ficha_drag_indicator, stringResource(R.string.drag_item, title(item)))
                    }
                    Column(Modifier.weight(1f).clickable { onOpen(item) }.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content(item) }
                    Box {
                        IconButton(onClick = { menu = true }) { FichaIcon(R.drawable.ficha_more_vert, stringResource(R.string.item_actions, title(item))) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            val index = items.indexOf(item)
                            DropdownMenuItem(text = { Text(stringResource(R.string.move_up)) }, enabled = index > 0,
                                onClick = { menu = false; onMove(index, index - 1) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.move_down)) }, enabled = index < items.lastIndex,
                                onClick = { menu = false; onMove(index, index + 1) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.remove)) }, onClick = { menu = false; onRemove(item) })
                        }
                    }
                }
                HorizontalDivider()
            }
        }
        item(key = "footer") { Column(Modifier.padding(16.dp)) { footer() } }
    }
}
