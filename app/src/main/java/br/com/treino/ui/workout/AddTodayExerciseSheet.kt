package br.com.treino.ui.workout

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.ui.components.*
import br.com.treino.ui.guides.*
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddTodayExerciseSheet(choices: List<Exercise>,canSaveTemplate: Boolean,busy: Boolean,error: Int?,
    onSave: (UUID,SessionExerciseAddition,Boolean) -> Unit,onDismiss: () -> Unit) {
    val guides=rememberExerciseGuides()
    var query by rememberSaveable { mutableStateOf("") }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var previewId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected=choices.firstOrNull { it.id.toString()==selectedId }
    ModalBottomSheet(onDismissRequest={if(!busy)onDismiss()},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        if(selected==null) Column(Modifier.fillMaxWidth().fillMaxHeight(.88f).imePadding()) {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.today_add_title),style=MaterialTheme.typography.titleLarge)
                EditorField(query,{query=it},stringResource(R.string.search_exercises),Modifier.testTag("today_search"),imeAction=ImeAction.Search)
            }
            LazyColumn(Modifier.weight(1f).testTag("today_exercise_choices")) {
                val filtered=choices.filter { matchesGuideQuery(it,guides[it.id],query) }
                if(filtered.isEmpty()) item { EmptyContent(stringResource(R.string.no_search_results)) }
                items(filtered,key={it.id}) { e ->
                    Row(Modifier.fillMaxWidth().clickable(enabled=!busy) { selectedId=e.id.toString() }.padding(horizontal=16.dp,vertical=12.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        ExerciseGuideThumbnail(guides[e.id],Modifier.size(56.dp).clip(MaterialTheme.shapes.small))
                        Column(Modifier.weight(1f)) { Text(localizedExerciseName(e,guides[e.id]));Text(guideEquipmentName(e.equipment),style=MaterialTheme.typography.bodySmall) }
                        IconButton(onClick={previewId=e.id.toString()}) { FichaIcon(R.drawable.ficha_guide,stringResource(R.string.guide_open_named,e.displayName)) }
                    }
                    HorizontalDivider()
                }
            }
        } else {
            val presetTime=selected.equipment in setOf("treadmill","bike","elliptical") || guides[selected.id]?.let { it.group=="Alongamentos" || it.variants.firstOrNull()?.static==true }==true
            var timed by rememberSaveable(selected.id) { mutableStateOf(presetTime) }
            var sets by rememberSaveable(selected.id) { mutableStateOf(if(presetTime)"1" else "3") }
            var minimum by rememberSaveable(selected.id) { mutableStateOf("6") }
            var maximum by rememberSaveable(selected.id) { mutableStateOf("10") }
            var duration by rememberSaveable(selected.id) { mutableStateOf(if(selected.equipment in setOf("treadmill","bike","elliptical"))"600" else "30") }
            var rest by rememberSaveable(selected.id) { mutableStateOf(if(presetTime)"0" else "60") }
            var future by rememberSaveable(selected.id) { mutableStateOf(false) }
            var invalid by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.today_add_title),style=MaterialTheme.typography.titleLarge)
                Text(localizedExerciseName(selected,guides[selected.id]),style=MaterialTheme.typography.titleMedium)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    listOf(false,true).forEachIndexed { index,value -> SegmentedButton(selected=timed==value,onClick={timed=value},shape=SegmentedButtonDefaults.itemShape(index,2),modifier=Modifier.fillMaxHeight().heightIn(min=48.dp)) {
                        Text(stringResource(if(value)R.string.today_duration_type else R.string.today_reps_type))
                    } }
                }
                EditorField(sets,{sets=it;invalid=false},stringResource(R.string.today_sets),Modifier.testTag("today_sets"),numeric=true)
                if(timed) DurationFields(duration,{duration=it;invalid=false},stringResource(R.string.today_duration),"today_duration")
                else Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    EditorField(minimum,{minimum=it;invalid=false},stringResource(R.string.today_min_reps),Modifier.weight(1f).testTag("today_min_reps"),numeric=true)
                    EditorField(maximum,{maximum=it;invalid=false},stringResource(R.string.today_max_reps),Modifier.weight(1f).testTag("today_max_reps"),numeric=true)
                }
                EditorField(rest,{rest=it;invalid=false},stringResource(R.string.today_rest),Modifier.testTag("today_rest"),numeric=true,imeAction=ImeAction.Done)
                Row(Modifier.fillMaxWidth().heightIn(min=56.dp).toggleable(future,enabled=canSaveTemplate && !busy,role=Role.Checkbox,onValueChange={future=it}).testTag("today_save_template"),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Checkbox(future,onCheckedChange=null,enabled=canSaveTemplate && !busy)
                    Text(stringResource(R.string.today_save_template),Modifier.weight(1f))
                }
                Text(stringResource(if(!canSaveTemplate)R.string.today_missing_template else if(future)R.string.today_future_hint else R.string.today_only_hint),style=MaterialTheme.typography.bodySmall)
                ErrorText(if(invalid)R.string.invalid_set_values else error)
                TreinoActionButtons(primaryText=stringResource(R.string.today_add),secondaryText=stringResource(R.string.cancel),onPrimary={
                    val value=runCatching {
                        SessionExerciseAddition(sets.toInt(),if(timed)SetPrescription(minDurationSeconds=duration.toInt(),maxDurationSeconds=duration.toInt())
                            else SetPrescription(minReps=minimum.toInt(),maxReps=maximum.toInt()),rest.toInt()).also { it.validate() }
                    }.getOrNull()
                    if(value==null)invalid=true else onSave(selected.id,value,future && canSaveTemplate)
                },onSecondary={selectedId=null},primaryEnabled=!busy,secondaryEnabled=!busy,primaryModifier=Modifier.testTag("confirm_today_exercise"))
                Spacer(Modifier.height(16.dp))
            }
        }
    }
    previewId?.let { id -> choices.firstOrNull { it.id.toString()==id }?.let { e -> ExerciseGuideDialog(e.displayName,guides[e.id],e.equipment,e.notes,onDismiss={previewId=null}) } }
}
