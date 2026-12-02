package br.com.treino.ui.guides

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.min
import kotlin.math.roundToInt
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import br.com.treino.R
import br.com.treino.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

internal fun exerciseAnimationSequence(count: Int): List<Int> = when {
    count <= 1 -> listOf(0)
    count == 2 -> listOf(0,1)
    else -> (0 until count).toList() + (count-2 downTo 1).toList()
}

private object GuideBitmaps {
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    fun load(context: Context, path: String, thumbnail: Boolean): ImageBitmap? {
        val key="$path:$thumbnail"
        val bitmap=cache.get(key) ?: runCatching {
            context.assets.open(path).use { input ->
                BitmapFactory.decodeStream(input,null,BitmapFactory.Options().apply { inSampleSize=if(thumbnail)4 else 1 })
            }?.also { cache.put(key,it) }
        }.getOrNull()
        return bitmap?.asImageBitmap()
    }
}

@Composable
fun ExerciseGuideFrame(variant: GuideVariant, frame: Int, modifier: Modifier = Modifier, thumbnail: Boolean = false) {
    val context = LocalContext.current.applicationContext
    val path = variant.atlas.takeIf { it.isNotBlank() }
    val loaded by produceState<Pair<String, ImageBitmap>?>(null, path, thumbnail) {
        value = path?.let { key -> withContext(Dispatchers.IO) { GuideBitmaps.load(context,key,thumbnail)?.let { key to it } } }
    }
    val bitmap = loaded?.takeIf { it.first == path }?.second
    val region = variant.regions.getOrNull(frame) ?: variant.regions.firstOrNull()
    Box(modifier.background(Color(0xFF0C0D0B)), contentAlignment=Alignment.Center) {
        if (bitmap != null && region != null) {
            Canvas(Modifier.fillMaxSize().testTag("guide_image_${path?.substringAfterLast('/')}_$frame")) {
                val left = (region.left * bitmap.width).roundToInt()
                val top = (region.top * bitmap.height).roundToInt()
                val width = ((region.right-region.left) * bitmap.width).roundToInt().coerceAtLeast(1)
                val height = ((region.bottom-region.top) * bitmap.height).roundToInt().coerceAtLeast(1)
                val scale = min(size.width/width, size.height/height)
                val target = IntSize((width*scale).roundToInt().coerceAtLeast(1), (height*scale).roundToInt().coerceAtLeast(1))
                drawImage(bitmap, srcOffset=IntOffset(left,top), srcSize=IntSize(width,height),
                    dstOffset=IntOffset(((size.width-target.width)/2).roundToInt(),((size.height-target.height)/2).roundToInt()), dstSize=target)
            }
        } else if (bitmap != null) {
            Image(bitmap, contentDescription=null, modifier=Modifier.fillMaxSize().testTag("guide_image_${path?.substringAfterLast('/')}"), contentScale=ContentScale.Fit)
        }
    }
}

@Composable
fun ExerciseGuideThumbnail(guide: ExerciseGuide?, modifier: Modifier = Modifier) {
    val variant=guide?.variants?.firstOrNull()
    if(variant != null) ExerciseGuideFrame(variant,0,modifier,thumbnail=true)
    else Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment=Alignment.Center) {
        FichaIcon(R.drawable.ficha_guide,null)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseGuideDialog(
    name: String,
    guide: ExerciseGuide?,
    equipment: String = "",
    notes: String = "",
    onDismiss: () -> Unit,
    onEdit: (() -> Unit)? = null,
) {
    val displayName=if(guide!=null && name==guide.originalName)guide.name else name
    var variantKey by rememberSaveable(guide?.id) { mutableStateOf(guide?.variants?.firstOrNull()?.key) }
    val variant=guide?.variants?.firstOrNull { it.key==variantKey } ?: guide?.variants?.firstOrNull()
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var motionAllowed by remember { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    val talkback=context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer=LifecycleEventObserver { _, _ ->
            resumed=lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            motionAllowed=ValueAnimator.areAnimatorsEnabled()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var playing by rememberSaveable(guide?.id,variant?.key) { mutableStateOf(variant?.static==false && motionAllowed && !talkback) }
    var frame by rememberSaveable(guide?.id,variant?.key) { mutableIntStateOf(0) }
    var slow by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var credits by remember { mutableStateOf(false) }
    LaunchedEffect(variant,playing,resumed,motionAllowed,slow) {
        if(variant!=null && playing && resumed && motionAllowed && !variant.static && variant.frameCount>1) {
            val sequence=exerciseAnimationSequence(variant.frameCount)
            var index=sequence.indexOf(frame).coerceAtLeast(0)
            while(isActive) {
                delay(if(slow)1400 else 850)
                index=(index+1)%sequence.size
                frame=sequence[index]
            }
        }
    }
    val close={if(expanded) { expanded=false;zoom=1f;pan=Offset.Zero } else onDismiss()}
    val guideDensity = LocalDensity.current
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        CompositionLocalProvider(LocalDensity provides guideDensity) {
        Surface(Modifier.fillMaxSize().testTag("exercise_guide_dialog"),color=MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().heightIn(min=64.dp).padding(horizontal=8.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                    IconButton(onClick=close) { FichaIcon(R.drawable.ficha_close,stringResource(if(expanded) R.string.guide_back else R.string.ficha_rest_close)) }
                    Column(Modifier.weight(1f).padding(horizontal=8.dp)) {
                        Text(displayName,style=MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.guide_how_to),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if(onEdit!=null && !expanded) IconButton(onClick=onEdit) { FichaIcon(R.drawable.ficha_edit_note,stringResource(R.string.edit_exercise)) }
                }
                HorizontalDivider()
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).testTag("guide_scroll").padding(16.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                    if(guide==null || variant==null) {
                        Text(stringResource(R.string.guide_unavailable),style=MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.guide_custom_hint))
                        if(equipment.isNotBlank()) Text(equipment)
                        if(notes.isNotBlank()) { Text(stringResource(R.string.notes),style=MaterialTheme.typography.titleMedium);Text(notes) }
                    } else {
                        if(!expanded) {
                            Text("${guide.groupLabel} · ${guide.equipmentLabel}",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                            if(name!=guide.originalName && name!=guide.name) Text(stringResource(R.string.guide_reference_name,guide.name),style=MaterialTheme.typography.bodySmall)
                            if(guide.variants.size>1) {
                                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                    guide.variants.forEach { v -> FilterChip(selected=v.key==variant.key,onClick={variantKey=v.key;frame=0},label={Text(v.title)}) }
                                }
                            }
                        }
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).clipToBounds().testTag("guide_animation").semantics {
                            contentDescription=if(playing && motionAllowed) "Demonstração animada de ${variant.title}" else "${variant.title}, quadro ${frame+1} de ${variant.frameCount}"
                            stateDescription=if(playing && motionAllowed) "Em reprodução" else "Pausada, quadro ${frame+1}"
                        }.then(if(expanded) Modifier.transformable(rememberTransformableState { scale,offset,_ ->
                            zoom=(zoom*scale).coerceIn(1f,2.5f);pan=if(zoom==1f)Offset.Zero else pan+offset
                        }) else Modifier)) {
                            ExerciseGuideFrame(variant,frame,Modifier.fillMaxSize().graphicsLayer {
                                scaleX=zoom;scaleY=zoom;translationX=pan.x;translationY=pan.y
                            })
                        }
                        MuscleLegend(variant)
                        Text(if(variant.static) stringResource(R.string.guide_static) else stringResource(R.string.guide_frame_count,frame+1,variant.frameCount),style=MaterialTheme.typography.labelMedium)
                        if(!variant.static) {
                            val playText = stringResource(if(playing && motionAllowed) R.string.guide_pause else R.string.guide_play)
                            val nextText = stringResource(R.string.guide_next_frame)
                            val advance = { playing=false; frame=(frame+1)%variant.frameCount }
                            if(LocalDensity.current.fontScale > 1.5f) {
                                Column(Modifier.fillMaxWidth().testTag("guide_playback_actions"), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                    TreinoOutlinedButton(onClick=advance, modifier=Modifier.fillMaxWidth(), contentPadding=PaddingValues(16.dp)) { Text(nextText) }
                                    TreinoButton(onClick={playing=!playing}, enabled=motionAllowed, modifier=Modifier.fillMaxWidth(), contentPadding=PaddingValues(16.dp)) { Text(playText) }
                                }
                            } else TreinoActionButtons(primaryText=playText, secondaryText=nextText,onPrimary={playing=!playing},
                                onSecondary=advance,primaryEnabled=motionAllowed,modifier=Modifier.testTag("guide_playback_actions"))
                            if(!motionAllowed) Text(stringResource(R.string.guide_reduce_motion),style=MaterialTheme.typography.bodySmall)
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                                if(!variant.static) FilterChip(selected=slow,onClick={slow=!slow},label={Text(stringResource(R.string.guide_slow))})
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick={expanded=!expanded;zoom=1f;pan=Offset.Zero},modifier=Modifier.heightIn(min=48.dp).testTag("guide_expand")) {
                                    Text(stringResource(if(expanded)R.string.guide_fit else R.string.guide_expand))
                                }
                            }
                        if(expanded) {
                            Row(Modifier.fillMaxWidth().semantics { stateDescription="Ampliação ${(zoom*100).toInt()}%" },horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                                IconButton(onClick={zoom=(zoom-.25f).coerceAtLeast(1f);if(zoom==1f)pan=Offset.Zero}) { FichaIcon(R.drawable.ficha_remove,stringResource(R.string.guide_zoom_out)) }
                                Text("${(zoom*100).toInt()}%",Modifier.weight(1f))
                                IconButton(onClick={zoom=(zoom+.25f).coerceAtMost(2.5f)}) { FichaIcon(R.drawable.ficha_add,stringResource(R.string.guide_zoom_in)) }
                            }
                            Text(stringResource(R.string.guide_zoom_hint),style=MaterialTheme.typography.bodySmall)
                        } else {
                            if(variant.note.isNotBlank()) Text(variant.note,style=MaterialTheme.typography.bodySmall)
                            Text(stringResource(R.string.guide_steps),style=MaterialTheme.typography.titleMedium)
                            variant.steps.forEachIndexed { i,text -> Text("${i+1}. $text") }
                            Text(stringResource(R.string.guide_cues),style=MaterialTheme.typography.titleMedium)
                            variant.cues.forEach { Text(it) }
                            TextButton(onClick={credits=true},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) { Text(stringResource(R.string.guide_credits)) }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
    }
    if(credits) GuideCredits(onDismiss={credits=false})
}

/** Text labels keep participation understandable without relying on color. */
@Composable
private fun MuscleLegend(variant: GuideVariant) {
    Column(Modifier.fillMaxWidth().testTag("guide_muscle_legend"), verticalArrangement=Arrangement.spacedBy(8.dp)) {
        listOf(Triple(variant.muscles, Color(0xFFE5614E), R.string.guide_primary_muscles),
            Triple(variant.secondaryMuscles, Color(0xFFCF9155), R.string.guide_secondary_muscles)).forEach { (names,color,label) ->
            if(names.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(8.dp), verticalAlignment=Alignment.Top) {
                Box(Modifier.padding(top=4.dp).size(14.dp).background(color, MaterialTheme.shapes.extraSmall))
                Text(stringResource(label,names.joinToString(" · ")),style=MaterialTheme.typography.bodyMedium,modifier=Modifier.weight(1f))
            }
        }
        Text(stringResource(R.string.guide_colors_explained), style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun GuideCredits(onDismiss: () -> Unit) {

    AlertDialog(onDismissRequest=onDismiss,title={Text(stringResource(R.string.guide_credits))},
        text={Column(Modifier.heightIn(max=400.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.guide_credit_text))
            Text(stringResource(R.string.guide_colors_explained),style=MaterialTheme.typography.bodySmall)
        }},confirmButton={TextButton(onClick=onDismiss) { Text(stringResource(R.string.ficha_rest_close)) }})
}
