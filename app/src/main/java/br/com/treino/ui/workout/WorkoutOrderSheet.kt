package br.com.treino.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.ui.components.*
import br.com.treino.ui.guides.rememberExerciseGuides
import java.util.UUID
import kotlinx.coroutines.delay

/** A local preview; one atomic write applies the final order only to the active session. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkoutOrderSheet(session: WorkoutSession, saving: Boolean, savedToken: UUID?, error: Int?,
    onSave: (List<UUID>,UUID)->Unit, onDismiss: ()->Unit, onApplied: (List<UUID>,UUID?)->Unit,initialId: UUID?=null) {
    var ids by rememberSaveable(session.id) {mutableStateOf(session.exercises.map {it.id.toString()})}
    // A write acknowledgement belongs to this composition; never restore a lost in-flight token.
    var submitted by remember {mutableStateOf<String?>(null)}
    var submittedIds by remember {mutableStateOf(emptyList<String>())}
    var submittedAnchor by remember {mutableStateOf<String?>(null)}
    var anchor by rememberSaveable {mutableStateOf(initialId?.toString())}
    val byId=session.exercises.associateBy {it.id.toString()}
    val valid=ids.size==byId.size && ids.toSet()==byId.keys
    val busy=submitted!=null && error==null
    val close={if(!busy)onDismiss()}
    val guides=rememberExerciseGuides()
    LaunchedEffect(savedToken,submitted) {
        if(submitted!=null && submitted==savedToken?.toString())onApplied(submittedIds.map(UUID::fromString),submittedAnchor?.let(UUID::fromString))
    }
    LaunchedEffect(error,saving) {if(error!=null && !saving)submitted=null}
    ModalBottomSheet(onDismissRequest=close,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.9f).padding(horizontal=16.dp).testTag("workout_order_sheet")) {
            Text(stringResource(R.string.workout_reorder),style=MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.workout_reorder_hint),Modifier.padding(vertical=8.dp),style=MaterialTheme.typography.bodyMedium)
            WorkoutOrderList(ids.mapNotNull(byId::get),enabled=valid && !saving && !busy,
                name={e->guides[e.exerciseId]?.let {if(e.exerciseNameSnapshot==it.originalName)it.name else e.exerciseNameSnapshot} ?:e.exerciseNameSnapshot},
                onMove={from,to->if(submitted==null && !saving){anchor=ids[from];ids=ids.toMutableList().apply {add(to,removeAt(from))}}},modifier=Modifier.weight(1f),
                initialIndex=ids.indexOf(initialId?.toString()).coerceAtLeast(0))
            if(!valid)Text(stringResource(R.string.workout_reorder_changed),color=MaterialTheme.colorScheme.error)
            ErrorText(error)
            TreinoActionButtons(primaryText=stringResource(if(busy)R.string.saving_workout else R.string.workout_reorder_save),secondaryText=stringResource(R.string.cancel),
                onPrimary={if(submitted==null){val token=UUID.randomUUID();submittedIds=ids.toList();submittedAnchor=anchor;submitted=token.toString();onSave(submittedIds.map(UUID::fromString),token)}},onSecondary=close,
                primaryEnabled=valid && !saving && !busy,secondaryEnabled=!busy,modifier=Modifier.padding(vertical=12.dp),primaryModifier=Modifier.testTag("save_workout_order"))
        }
    }
}

/** Handle-only immediate drag; explicit arrows also work with touch exploration and large fonts. */
@Composable
internal fun WorkoutOrderList(items: List<ExerciseSession>, enabled: Boolean, name: (ExerciseSession)->String,
    onMove: (Int,Int)->Unit,modifier: Modifier=Modifier,initialIndex: Int=0) {
    val list=rememberLazyListState(initialFirstVisibleItemIndex=initialIndex.coerceIn(0,items.lastIndex.coerceAtLeast(0)))
    var dragged by remember {mutableStateOf<UUID?>(null)}
    var position by remember {mutableFloatStateOf(0f)}
    var height by remember {mutableIntStateOf(0)}
    val latestItems by rememberUpdatedState(items)
    val latestMove by rememberUpdatedState(onMove)
    val moveAtPosition={
        val center=position+height/2f
        val target=list.layoutInfo.visibleItemsInfo.firstOrNull {it.key!=dragged && center>=it.offset && center<=it.offset+it.size}
        val from=latestItems.indexOfFirst {it.id==dragged};val to=latestItems.indexOfFirst {it.id==target?.key}
        if(enabled && from>=0 && to>=0 && from!=to)latestMove(from,to)
    }
    LaunchedEffect(dragged,enabled) {
        while(dragged!=null && enabled) {
            val layout=list.layoutInfo
            val distance=when {
                position<layout.viewportStartOffset+60->-14f
                position+height>layout.viewportEndOffset-60->14f
                else->0f
            }
            if(distance!=0f){list.scrollBy(distance);moveAtPosition()}
            delay(16)
        }
    }
    LazyColumn(state=list,modifier=modifier.fillMaxWidth().testTag("workout_order_list")) {
        itemsIndexed(items,key={_,e->e.id}) {index,item->
            val title=name(item)
            val dragging=dragged==item.id
            Row(Modifier.fillMaxWidth().zIndex(if(dragging)1f else 0f).graphicsLayer {
                translationY=if(dragging)position-(list.layoutInfo.visibleItemsInfo.firstOrNull {it.key==item.id}?.offset ?:position.toInt()) else 0f
            }.background(if(dragging)MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface)
                .testTag("order_row_${item.id}"),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).testTag("order_drag_${item.id}").pointerInput(item.id,enabled) {
                    if(enabled)detectDragGestures(onDragStart={list.layoutInfo.visibleItemsInfo.firstOrNull {it.key==item.id}?.let {
                        dragged=item.id;position=it.offset.toFloat();height=it.size
                    }},onDragEnd={dragged=null},onDragCancel={dragged=null}) {change,amount->change.consume();position+=amount.y;moveAtPosition()}
                },contentAlignment=Alignment.Center) {FichaIcon(R.drawable.ficha_drag_indicator,stringResource(R.string.workout_reorder_drag,title))}
                Column(Modifier.weight(1f).padding(vertical=12.dp)) {
                    Text(title,style=MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.workout_reorder_position,index+1,items.size),style=MaterialTheme.typography.labelSmall)
                }
                IconButton(onClick={onMove(index,index-1)},enabled=enabled && index>0,modifier=Modifier.size(48.dp).testTag("order_up_${item.id}")) {
                    FichaIcon(R.drawable.ficha_arrow_up,stringResource(R.string.workout_reorder_up,title))
                }
                IconButton(onClick={onMove(index,index+1)},enabled=enabled && index<items.lastIndex,modifier=Modifier.size(48.dp).testTag("order_down_${item.id}")) {
                    FichaIcon(R.drawable.ficha_arrow_down,stringResource(R.string.workout_reorder_down,title))
                }
            }
            HorizontalDivider()
        }
    }
}
