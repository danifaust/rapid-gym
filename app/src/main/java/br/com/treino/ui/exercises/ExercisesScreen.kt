package br.com.treino.ui.exercises

import br.com.treino.ui.components.TreinoButton as Button

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import br.com.treino.domain.model.Exercise
import br.com.treino.ui.guides.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import br.com.treino.R
import br.com.treino.domain.repository.ExerciseRepository
import br.com.treino.ui.components.*

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExercisesScreen(repository: ExerciseRepository) {
    val vm: ExercisesViewModel = viewModel(factory = simpleViewModelFactory { ExercisesViewModel(repository) })
    val state by vm.state.collectAsStateWithLifecycle()
    val guides=rememberExerciseGuides()
    var filter by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    var group by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var gear by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var groupMenu by remember { mutableStateOf(false) }
    var gearMenu by remember { mutableStateOf(false) }
    var previewId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val all=state.allExercises
    val visible=all.filter { exercise ->
        val guide=guides[exercise.id]
        (filter==0 || filter==1 && !exercise.isCustom || filter==2 && exercise.isCustom) &&
            (group==null || guide?.group==group) &&
            (gear==null || exercise.equipment==gear || guide?.equipmentTags?.contains(gear)==true) &&
            matchesGuideQuery(exercise,guide,state.query)
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            EditorField(state.query,vm::search,stringResource(R.string.search_exercises),Modifier.testTag("exercise_search"), imeAction=androidx.compose.ui.text.input.ImeAction.Search)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                listOf(R.string.ficha_filter_all,R.string.ficha_filter_standard,R.string.ficha_filter_custom).forEachIndexed { index,label ->
                    SegmentedButton(selected=filter==index,onClick={filter=index},shape=SegmentedButtonDefaults.itemShape(index,3),
                        modifier=Modifier.fillMaxHeight().heightIn(min=48.dp)) { Text(stringResource(label)) }
                }
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    TreinoOutlinedButton(onClick={groupMenu=true},modifier=Modifier.fillMaxWidth().fillMaxHeight().testTag("guide_group_filter")) {
                        Text(group?.let { guideGroupName(it) } ?: stringResource(R.string.guide_group_all))
                    }
                    DropdownMenu(groupMenu,{groupMenu=false}) {
                        DropdownMenuItem(text={Text(stringResource(R.string.guide_group_all))},onClick={group=null;groupMenu=false})
                        listOf("Peito","Costas","Ombros","Braços","Pernas","Abdômen","Cardio","Alongamentos").forEach { item ->
                            DropdownMenuItem(text={Text(guideGroupName(item))},onClick={group=item;groupMenu=false})
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    TreinoOutlinedButton(onClick={gearMenu=true},modifier=Modifier.fillMaxWidth().fillMaxHeight().testTag("guide_equipment_filter")) {
                        Text(gear?.let { guideEquipmentName(it) } ?: stringResource(R.string.guide_equipment_all))
                    }
                    DropdownMenu(gearMenu,{gearMenu=false}) {
                        DropdownMenuItem(text={Text(stringResource(R.string.guide_equipment_all))},onClick={gear=null;gearMenu=false})
                        listOf("machine","cable","dumbbell","barbell","bodyweight","treadmill","bike","elliptical").forEach { code ->
                            DropdownMenuItem(text={Text(guideEquipmentName(code))},onClick={gear=code;gearMenu=false})
                        }
                    }
                }
            }
            Button(onClick={vm.edit(null)},modifier=Modifier.fillMaxWidth()) { Text(stringResource(R.string.new_exercise)) }
            Text(androidx.compose.ui.res.pluralStringResource(R.plurals.exercise_count,visible.size,visible.size),style=MaterialTheme.typography.labelMedium)
        }
        LazyColumn(Modifier.weight(1f).testTag("exercise_library_list")) {
            if(visible.isEmpty()) item { EmptyContent(stringResource(R.string.no_search_results)) }
            items(visible,key={it.id}) { exercise ->
                val guide=guides[exercise.id]
                Row(Modifier.fillMaxWidth().clickable(onClickLabel=stringResource(R.string.guide_open_named,exercise.displayName)) {
                    previewId=exercise.id.toString()
                }.padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    ExerciseGuideThumbnail(guide,Modifier.size(72.dp).clip(MaterialTheme.shapes.small))
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text(localizedExerciseName(exercise,guide),style=MaterialTheme.typography.titleMedium)
                        Text(guide?.let { "${it.groupLabel} · ${it.equipmentLabel}" } ?: exercise.equipment,style=MaterialTheme.typography.bodySmall)
                        Text(stringResource(if(exercise.isCustom) R.string.custom_exercise else R.string.built_in_exercise),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick={vm.edit(exercise)}) { FichaIcon(R.drawable.ficha_edit_note,stringResource(R.string.guide_edit_named,exercise.displayName)) }
                }
                HorizontalDivider()
            }
        }
    }
    previewId?.let { id -> all.firstOrNull { it.id.toString()==id }?.let { exercise ->
        ExerciseGuideDialog(exercise.displayName,guides[exercise.id],exercise.equipment,exercise.notes,
            onDismiss={previewId=null},onEdit={previewId=null;vm.edit(exercise)})
    } }
    state.form?.let { form ->
        val initial = remember(form.original?.id) { form }
        var discard by remember { mutableStateOf(false) }
        val close = { if (!state.busy) { if (form != initial) discard = true else vm.closeForm() } }
        ModalBottomSheet(onDismissRequest = close,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(if (form.original == null) R.string.new_exercise else R.string.edit_exercise), style = MaterialTheme.typography.titleLarge)
                EditorField(form.name, { value -> vm.update { it.copy(name = value) } }, stringResource(R.string.name), Modifier.testTag("exercise_name"))
                EditorField(form.equipment, { value -> vm.update { it.copy(equipment = value) } }, stringResource(R.string.equipment))
                EditorField(form.notes, { value -> vm.update { it.copy(notes = value) } }, stringResource(R.string.notes), singleLine = false)
                EditorField(form.aliases, { value -> vm.update { it.copy(aliases = value) } }, stringResource(R.string.aliases_one_per_line), Modifier.testTag("exercise_aliases"), singleLine = false)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    form.aliases.lines().filter { it.isNotBlank() }.distinct().forEach { alias ->
                        InputChip(selected = false, onClick = { vm.update { old -> old.copy(aliases = old.aliases.lines().filterNot { it == alias }.joinToString("\n")) } },
                            label = { Text(alias) }, trailingIcon = { FichaIcon(R.drawable.ficha_close, stringResource(R.string.ficha_remove_alias, alias), Modifier.size(16.dp)) })
                    }
                }
                ErrorText(state.error)
                TreinoActionButtons(primaryText = stringResource(R.string.save), secondaryText = stringResource(R.string.cancel),
                    onPrimary = vm::save, onSecondary = close, primaryEnabled = !state.busy, secondaryEnabled = !state.busy,
                    primaryModifier = Modifier.testTag("save_exercise"))
                Spacer(Modifier.height(24.dp))
            }
        }
        if (discard) ConfirmDialog(R.string.discard_title, R.string.discard_message, R.string.discard,
            onConfirm = { discard = false; vm.closeForm() }, onDismiss = { discard = false })

    }
}
