package br.com.treino.ui.programs

import br.com.treino.ui.components.TreinoButton as Button
import br.com.treino.ui.components.TreinoOutlinedButton as OutlinedButton

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.*
import androidx.compose.ui.unit.dp
import br.com.treino.R
import br.com.treino.domain.model.Program
import br.com.treino.ui.components.EmptyContent
import br.com.treino.ui.components.FichaTag
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProgramsScreen(programs: List<Program>, onCreate: () -> Unit, onEdit: (UUID) -> Unit, onImport: (Boolean) -> Unit, onExport: (UUID) -> Unit, selectedProgramId: UUID? = null) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onCreate, modifier = Modifier.fillMaxWidth().testTag("create_program")) { Text(stringResource(R.string.new_program)) }
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onImport(false) }, modifier = Modifier.weight(1f).fillMaxHeight().testTag("import_program")) { Text(stringResource(R.string.import_program)) }
                    OutlinedButton(onClick = { onImport(true) }, modifier = Modifier.weight(1f).fillMaxHeight().testTag("example_program")) { Text(stringResource(R.string.example_abc)) }
                }
            }
        }
        if (programs.isEmpty()) item { EmptyContent(stringResource(R.string.no_programs)) }
        items(programs, key = { it.id }) { p ->
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(p.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("program_title_${p.id}"))
                    if (p.id == selectedProgramId) FichaTag(stringResource(R.string.ficha_in_use), icon = R.drawable.ficha_list_alt)
                    if (p.description.isNotEmpty()) Text(p.description)
                    Text(pluralStringResource(R.plurals.workout_count, p.workouts.size, p.workouts.size))
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    p.workouts.forEach { Text(it.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("program_workout_${it.id}")) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onEdit(p.id) }) { Text(stringResource(R.string.edit)) }
                    TextButton(onClick = { onExport(p.id) }) { Text(stringResource(R.string.export_program)) }
                }
                HorizontalDivider()
            }
        }
    }
}
