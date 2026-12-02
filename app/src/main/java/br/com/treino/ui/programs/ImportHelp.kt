package br.com.treino.ui.programs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import br.com.treino.R
import br.com.treino.ui.components.*

/** This is parsed by the same v1 importer in regression tests. Weights are intentionally absent. */
internal val importJsonExample="""
{
  "schema_version": 1,
  "type": "program",
  "program": {
    "name": "Programa exemplo",
    "workouts": [{
      "name": "Treino A",
      "exercises": [
        {
          "exercise": {"name": "Supino reto com barra", "equipment": "barbell"},
          "prescription": {"sets": 3, "reps": {"min": 8, "max": 12}, "rest_seconds": 60}
        },
        {
          "exercise": {"name": "Agachamento livre com barra", "equipment": "barbell"},
          "prescription": {
            "sets": [{"type": "working", "reps": 12}, {"type": "working", "reps": 10}, {"type": "working", "reps": 10}, {"type": "working", "reps": 8}],
            "rest_seconds": 90
          }
        },
        {
          "exercise": {"name": "Prancha", "equipment": "bodyweight"},
          "prescription": {"sets": 1, "duration_seconds": {"min": 30, "max": 45}, "rest_seconds": 30}
        }
      ]
    }]
  }
}
""".trimIndent()

internal fun importAiPrompt(context:Context)=listOf(
    R.string.import_ai_intro,R.string.import_schema_rules,R.string.import_sets_rules,
    R.string.import_time_rules,R.string.import_limits_rules,R.string.import_ai_equipment
).joinToString("\n\n") { context.getString(it) }+"\n\n"+importJsonExample+"\n\n"+context.getString(R.string.import_ai_end)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImportHelpActions() {
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    val context=LocalContext.current
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        TreinoOutlinedButton(onClick={sheet="format"},modifier=Modifier.weight(1f).fillMaxHeight().testTag("import_format_help")) { Text(stringResource(R.string.import_format_open)) }
        TreinoOutlinedButton(onClick={sheet="prompt"},modifier=Modifier.weight(1f).fillMaxHeight().testTag("import_ai_help")) { Text(stringResource(R.string.import_ai_open)) }
    }
    sheet?.let { mode ->
        var copied by remember(mode) { mutableStateOf(false) }
        ModalBottomSheet(onDismissRequest={sheet=null},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(.9f).padding(horizontal=16.dp)) {
                Text(stringResource(if(mode=="prompt")R.string.import_ai_title else R.string.import_format_title),style=MaterialTheme.typography.titleLarge)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical=16.dp).testTag("import_help_scroll"),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                    SelectionContainer {
                        if(mode=="prompt") Text(importAiPrompt(context),Modifier.testTag("import_prompt_text"))
                        else Column(verticalArrangement=Arrangement.spacedBy(16.dp)) {
                            listOf(R.string.import_schema_rules,R.string.import_sets_rules,R.string.import_time_rules,R.string.import_limits_rules).forEach { Text(stringResource(it)) }
                            Text(stringResource(R.string.import_example_title),style=MaterialTheme.typography.titleMedium)
                            Text(importJsonExample,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                TreinoActionButtons(primaryText=stringResource(if(copied)R.string.import_copied else if(mode=="prompt")R.string.import_copy_prompt else R.string.import_copy_example),
                    secondaryText=stringResource(R.string.ficha_rest_close),onPrimary={
                        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Treino",if(mode=="prompt")importAiPrompt(context)else importJsonExample));copied=true
                    },onSecondary={sheet=null},modifier=Modifier.padding(vertical=16.dp),primaryModifier=Modifier.testTag("copy_import_help"))
            }
        }
    }
}
