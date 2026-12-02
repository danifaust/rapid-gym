package br.com.treino.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.*
import br.com.treino.ui.components.*
import br.com.treino.ui.theme.RapidLime
import br.com.treino.ui.theme.TreinoShape
import br.com.treino.ui.theme.TreinoType
import br.com.treino.ui.theme.training
import br.com.treino.ui.workout.weightUnitLabel
import java.time.Instant
import java.util.UUID
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgressScreen(sessions: List<WorkoutSession>, unit: WeightUnit, initialExerciseId: UUID? = null,
    onBack: () -> Unit, onWorkout: (UUID) -> Unit) {
    val choices = remember(sessions) { sessions.filter { it.finishedAt != null }.sortedByDescending { it.startedAt }
        .flatMap { it.exercises }.filter { it.exerciseId != null }.distinctBy { it.exerciseId } }
    var selected by rememberSaveable(initialExerciseId) { mutableStateOf(initialExerciseId?.toString()) }
    val id = selected?.let { runCatching { UUID.fromString(it) }.getOrNull() } ?: choices.firstOrNull()?.exerciseId
    val exercise = choices.firstOrNull { it.exerciseId == id }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var metricName by rememberSaveable { mutableStateOf(ProgressMetric.LOAD.name) }
    var days by rememberSaveable { mutableStateOf<Int?>(null) }
    val all = remember(sessions,id) { id?.let { exerciseProgress(sessions,it) }.orEmpty() }
    val metrics = remember(all) { ProgressMetric.entries.filter { m -> all.any { it.value(m) != null } } }
    val metric = ProgressMetric.valueOf(metricName).takeIf { it in metrics } ?: metrics.firstOrNull() ?: ProgressMetric.LOAD
    val points = remember(all,days,metric) { progressInPeriod(all,days,Instant.now()).filter { it.value(metric)!=null } }
    EditorFrame(stringResource(R.string.progress_title),onBack) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize().testTag("progress_list"),
            contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            item {
                TreinoOutlinedButton(onClick={choosing=true},modifier=Modifier.fillMaxWidth().testTag("progress_choose")) {
                    Text(exercise?.exerciseNameSnapshot ?: stringResource(R.string.progress_exercise))
                }
            }
            if(all.isEmpty()) item { EmptyContent(stringResource(R.string.progress_empty)) }
            else {
                item {
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        listOf(30,90,null).forEach { period -> FilterChip(selected=days==period,onClick={days=period},
                            label={Text(if(period==null) stringResource(R.string.progress_all_time) else stringResource(R.string.progress_days,period))}) }
                    }
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        metrics.forEach { m -> FilterChip(selected=metric==m,onClick={metricName=m.name},
                            modifier=Modifier.testTag("metric_${m.name}"),label={Text(metricTitle(m))}) }
                    }
                }
                item {
                    ProgressCard(points, metric, unit, onWorkout)
                }
                item {
                    Text(stringResource(R.string.progress_records),style=MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.progress_all_time),style=MaterialTheme.typography.bodySmall)
                    metrics.forEach { m ->
                        val best=all.filter { it.value(m)!=null }.maxBy { it.value(m)!! }
                        Row(Modifier.fillMaxWidth().clickable { onWorkout(best.sessionId) }.padding(vertical=12.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(recordTitle(m),style=MaterialTheme.typography.titleSmall)
                                Text(historyDate(best.date),style=MaterialTheme.typography.bodySmall)
                            }
                            Text(progressValue(best.value(m)!!,m,unit),style=MaterialTheme.typography.titleSmall)
                        }
                        HorizontalDivider()
                    }
                }
                item { Text(stringResource(R.string.progress_results),style=MaterialTheme.typography.titleLarge) }
                points.asReversed().forEach { point -> item(key=point.sessionId) {
                    Row(Modifier.fillMaxWidth().clickable { onWorkout(point.sessionId) }.padding(vertical=8.dp)
                        .testTag("progress_result_${point.sessionId}"),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) { Text(historyDate(point.date));Text(point.workout,style=MaterialTheme.typography.bodySmall) }
                        Text(progressValue(point.value(metric)!!,metric,unit))
                    }
                } }
                item { Text(stringResource(R.string.progress_working_only),style=MaterialTheme.typography.bodySmall) }
            }
        }
    }
    if(choosing) ModalBottomSheet(onDismissRequest={choosing=false}) {
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp)) {
            EditorField(query,{query=it},stringResource(R.string.search_exercises),imeAction=androidx.compose.ui.text.input.ImeAction.Search)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=440.dp),contentPadding=PaddingValues(bottom=24.dp)) {
                choices.filter { normalizeExerciseName(it.exerciseNameSnapshot).contains(normalizeExerciseName(query)) }.forEach { choice ->
                    item(key=choice.exerciseId) { TextButton(onClick={selected=choice.exerciseId.toString();choosing=false},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) { Text(choice.exerciseNameSnapshot) } }
                }
            }
        }
    }
}

private fun chartDate(date:Instant)=java.time.format.DateTimeFormatter.ofPattern("dd/MM/yy").withZone(java.time.ZoneId.systemDefault()).format(date)

@Composable
private fun ProgressCard(points: List<ExerciseProgressPoint>, metric: ProgressMetric, unit: WeightUnit, onWorkout: (UUID) -> Unit) {
    Surface(shape = TreinoShape.panel, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(metricTitle(metric), style = MaterialTheme.typography.titleMedium)
            if (points.isEmpty()) {
                Text(stringResource(R.string.progress_no_period), style = MaterialTheme.typography.bodyMedium)
            } else {
                val best = points.maxOf { it.value(metric)!! }
                Text(progressValue(best, metric, unit), style = TreinoType.largeNumber)
                ProgressChart(points, metric, onWorkout)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(chartDate(points.first().date), Modifier.weight(1f), style = TreinoType.compactNumber,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (points.size > 1) Text(chartDate(points.last().date), Modifier.weight(1f),
                        style = TreinoType.compactNumber, textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val change = points.last().value(metric)!! - points.first().value(metric)!!
                if (points.size > 1 && change != 0.0) {
                    val sign = if (change > 0) "+" else "−"
                    val colors = MaterialTheme.colorScheme
                    Surface(shape = TreinoShape.field, color = if (change > 0) MaterialTheme.training.completedContainer else colors.surfaceVariant,
                        contentColor = if (change > 0) MaterialTheme.training.completed else colors.onSurfaceVariant) {
                        Text(stringResource(R.string.progress_chart_delta, sign + progressValue(abs(change), metric, unit)),
                            Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                    }
                }
                Text(stringResource(R.string.progress_chart_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable private fun metricTitle(m:ProgressMetric) = stringResource(when(m) {
    ProgressMetric.LOAD->R.string.progress_weight;ProgressMetric.VOLUME->R.string.progress_volume
    ProgressMetric.REPS->R.string.progress_reps;ProgressMetric.DURATION->R.string.progress_duration })
@Composable private fun recordTitle(m:ProgressMetric) = stringResource(when(m) {
    ProgressMetric.LOAD->R.string.progress_load_record;ProgressMetric.VOLUME->R.string.progress_volume_record
    ProgressMetric.REPS->R.string.progress_reps_record;ProgressMetric.DURATION->R.string.progress_duration_record })
@Composable private fun progressValue(value:Double,metric:ProgressMetric,unit:WeightUnit):String = when(metric) {
    ProgressMetric.LOAD,ProgressMetric.VOLUME->"${formatWorkoutNumber(displayWeight(value,unit))} ${weightUnitLabel(unit)}"
    ProgressMetric.REPS->"${value.toInt()} rep."
    ProgressMetric.DURATION->"${value.toInt()/60} min ${value.toInt()%60} s"
}

@Composable
private fun ProgressChart(points: List<ExerciseProgressPoint>, metric: ProgressMetric, onWorkout: (UUID) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val maximum = points.maxOf { it.value(metric)!! }.takeIf { it > 0 } ?: 1.0
    val openWorkout by rememberUpdatedState(onWorkout)
    val description = stringResource(R.string.progress_chart_accessibility, points.size)
    Canvas(Modifier.fillMaxWidth().height(148.dp).testTag("progress_chart")
        .semantics { contentDescription = description }
        .pointerInput(points) {
            detectTapGestures { offset ->
                val index = (offset.x / size.width * points.size).toInt().coerceIn(points.indices)
                openWorkout(points[index].sessionId)
            }
        }) {
        val baseline = size.height - 1.dp.toPx()
        val availableHeight = baseline - 8.dp.toPx()
        val slotWidth = size.width / points.size
        val barWidth = (slotWidth * .68f).coerceAtMost(40.dp.toPx())
        val corner = CornerRadius(minOf(4.dp.toPx(), barWidth / 2))

        // One evenly spaced bar per workout. Both the bars and the grid use a zero baseline.
        for (fraction in listOf(.5f, 1f)) {
            val y = baseline - availableHeight * fraction
            drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        }
        points.forEachIndexed { index, point ->
            val height = (availableHeight * (point.value(metric)!! / maximum).toFloat()).coerceAtLeast(1.dp.toPx())
            val origin = Offset(slotWidth * (index + .5f) - barWidth / 2, baseline - height)
            val bar = Size(barWidth, height)
            val latest = index == points.lastIndex
            drawRoundRect(if (latest) RapidLime else colors.onSurfaceVariant, origin, bar, corner)
            if (latest && barWidth >= 2.dp.toPx()) {
                drawRoundRect(colors.primary, origin, bar, corner, style = Stroke(1.dp.toPx()))
            }
        }
        drawLine(colors.outline, Offset(0f, baseline), Offset(size.width, baseline), 1.dp.toPx())
    }
}
