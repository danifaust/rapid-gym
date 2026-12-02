package br.com.treino.ui

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.importexport.importer.ProgramParser
import br.com.treino.ui.components.*
import br.com.treino.ui.localization.*
import br.com.treino.ui.programs.*
import br.com.treino.ui.settings.SettingsScreen
import br.com.treino.ui.theme.TreinoTheme
import br.com.treino.ui.workout.*
import br.com.treino.ui.history.SavedWorkoutSummary
import java.io.File
import java.time.Instant
import java.util.Locale
import java.util.UUID
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=Application::class,qualifiers="pt-rBR-w360dp-h891dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RefinementUiTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    @Composable private fun Language(tag:String,large:Boolean=false,content: @Composable () -> Unit) {
        val base=LocalContext.current
        val currentConfiguration=LocalConfiguration.current
        // Dialog roots read the Activity configuration, as they do after a real locale recreation.
        val configuration=remember(tag,large) { Configuration(currentConfiguration).apply {
            setLocale(Locale.forLanguageTag(tag))
            fontScale=if(large)2f else 1f
            @Suppress("DEPRECATION")
            base.resources.updateConfiguration(this,base.resources.displayMetrics)
        } }
        val context=remember(tag,large) {base.createConfigurationContext(configuration)}
        val density=LocalDensity.current
        CompositionLocalProvider(LocalContext provides context,LocalConfiguration provides configuration,
            LocalDensity provides Density(density.density,if(large)2f else 1f)) {TreinoTheme(darkTheme=true) {Surface(Modifier.fillMaxSize(),content=content)}}
    }
    private fun capture(name:String,folder:String="refinement-0.10.0")=compose.runOnIdle {
        val root=ShadowDialog.getShownDialogs().lastOrNull {it.isShowing}?.window?.decorView ?: compose.activity.window.decorView
        val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888);root.draw(Canvas(bitmap))
        File("build/outputs/$folder/$name.png").apply {parentFile!!.mkdirs()}.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }
    @Test fun workoutInputsAndSavedVolumesFollowLanguageWithoutChangingResults() {
        val previous=Locale.getDefault()
        var tag by mutableStateOf("pt-BR")
        val sid=UUID.randomUUID();val eid=UUID.randomUUID();val at=Instant.parse("2026-11-20T12:00:00Z")
        val set=SetLog(UUID.randomUUID(),eid,0,SetType.WORKING,SetPrescription(minReps=6,maxReps=15),100.5,13,null,SetStatus.COMPLETED,at)
        val exercise=ExerciseSession(eid,sid,null,null,"Exercício de teste","",0,"",60,listOf(set))
        val session=WorkoutSession(sid,null,"Treino de teste",at,at.plusSeconds(120),"",null,listOf(exercise))
        try {
            compose.setContent {Language(tag) {Column {
                Text(stringResource(R.string.history))
                WorkoutSetRow(set,exercise.exerciseNameSnapshot,WorkoutUiState(session=session,loading=false),{},{_,_->},{},{},{},{})
                SavedWorkoutSummary(session,WeightUnit.KG)
            }}}
            for((language,weight,volume) in listOf(
                Triple("pt-BR","100,5","1.306,5"),
                Triple("en","100.5","1,306.5"),
                Triple("es","100,5","1.306,5"),
            )) {
                compose.runOnIdle {Locale.setDefault(Locale.forLanguageTag(language));tag=language}
                compose.onNodeWithTag("weight_${set.id}").assertTextContains(weight)
                compose.onNodeWithText(volume,substring=true).assertIsDisplayed()
                assertEquals(100.5,set.weightKg!!,0.0);assertEquals(13,set.reps)
                capture("numbers-$language","numbers-0.10.2")
            }
        } finally {compose.runOnIdle {Locale.setDefault(previous)}}
    }
    @Test fun settingsHideExplanationsAndLanguagePickerRendersAllThreeLanguages() {
        var tag by mutableStateOf("pt-BR")
        var large by mutableStateOf(false)
        var language by mutableStateOf(AppLanguage.PORTUGUESE)
        compose.setContent {Language(tag,large) {
            SettingsScreen(AppSettings(),false,{},{},{},{},language=language,onLanguage={language=it;tag=it.tag},hyperOs=true,batteryUnrestricted=false)
        }}
        compose.onNodeWithText("O toque usa o volume de alarme do Android.",substring=true).assertDoesNotExist()
        capture("settings-pt")
        compose.onNodeWithContentDescription("Informações sobre Alerta de descanso").performClick()
        compose.onNodeWithText("O toque usa o volume de alarme do Android.",substring=true).assertExists()
        compose.onNodeWithText("Entendi").performClick()
        compose.onNodeWithTag("language_entry").performScrollTo().performClick()
        compose.onNodeWithTag("language_ENGLISH").performClick()
        compose.onNodeWithText("Rest timer").performScrollTo().assertExists();capture("settings-en")
        compose.onNodeWithTag("language_entry").performScrollTo().performClick()
        compose.onNodeWithTag("language_SPANISH").performClick()
        compose.onNodeWithText("Temporizador de descanso").performScrollTo().assertExists();capture("settings-es")
        compose.onNodeWithTag("rest_permissions_entry").performScrollTo().performClick()
        compose.onNodeWithText("Revisa las alarmas exactas,",substring=true).assertExists();capture("permissions-es")
        compose.onNodeWithText("Entendido").performClick()
        compose.runOnIdle {large=true}
        compose.onNodeWithTag("language_entry").performScrollTo().performClick()
        compose.onNodeWithTag("language_SPANISH").performScrollTo().assertIsDisplayed()
        capture("language-picker-es-200")
    }
    @Test fun importHelpCopiesValidExampleAndUsablePromptInEachLanguageWithEqualActionHeights() {
        var tag by mutableStateOf("pt-BR");var large by mutableStateOf(false)
        compose.setContent {Language(tag,large) {Column {ImportHelpActions()}}}
        val clipboard=ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
        for(language in listOf("pt-BR","en","es")) {
            compose.runOnIdle {tag=language;large=language=="es"}
            val format=compose.onNodeWithTag("import_format_help").fetchSemanticsNode().boundsInRoot
            val prompt=compose.onNodeWithTag("import_ai_help").fetchSemanticsNode().boundsInRoot
            assertEquals(format.height,prompt.height,.1f)
            compose.onNodeWithTag("import_format_help").performClick()
            compose.onNodeWithTag("copy_import_help").performClick()
            val json=clipboard.primaryClip!!.getItemAt(0).text.toString()
            assertEquals(3,ProgramParser().parse(json).workouts.single().exercises.size)
            val close=when(language) {"pt-BR"->"Fechar";"en"->"Close";else->"Cerrar"}
            capture("import-format-$language")
            compose.onNodeWithText(close).performClick()
            compose.onNodeWithTag("import_ai_help").performClick()
            compose.onNodeWithTag("copy_import_help").performClick()
            val copied=clipboard.primaryClip!!.getItemAt(0).text.toString()
            assertTrue(copied.contains("schema_version"));assertTrue(copied.contains("duration_seconds"));assertTrue(copied.contains(importJsonExample))
            capture("import-prompt-$language")
            compose.onNodeWithText(close).performClick()
        }
    }
    @Test fun completedHighlightIsSymmetricAndPreviousResultsAreAbsentWhilePrescriptionRemainsClear() {
        val sid=UUID.randomUUID();val eid=UUID.randomUUID();val at=Instant.parse("2026-11-20T12:00:00Z")
        val set=SetLog(UUID.randomUUID(),eid,0,SetType.WORKING,SetPrescription(minReps=6,maxReps=10),10.0,10,null,SetStatus.COMPLETED,at)
        val exercise=ExerciseSession(eid,sid,null,null,"Exercício de teste","",0,"",60,listOf(set))
        val session=WorkoutSession(sid,null,"A",at,null,"",null,listOf(exercise))
        compose.setContent {Language("pt-BR") {Column {
            ExerciseHeader(exercise,exercise,WeightUnit.KG,{},false,false,false,true,{}, {})
            WorkoutSetRow(set,exercise.exerciseNameSnapshot,WorkoutUiState(session=session,loading=false),{},{_,_->},{},{},{},{})
        }}}
        compose.onNodeWithText("Anterior",substring=true).assertDoesNotExist()
        compose.onNodeWithText("série").assertExists();compose.onNodeWithText("repetições").assertExists();compose.onNodeWithText("descanso").assertExists()
        val highlighted=compose.onNodeWithTag("set_highlight_${set.id}").fetchSemanticsNode().boundsInRoot
        val field=compose.onNodeWithTag("weight_${set.id}").fetchSemanticsNode().boundsInRoot
        assertEquals(field.top-highlighted.top,highlighted.bottom-field.bottom,.1f)
        assertTrue(field.top-highlighted.top>=8f)
        val status=compose.onNodeWithTag("achievement_${set.id}",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        assertTrue(status.top>=highlighted.bottom)
        capture("workout-highlight-and-targets")
    }
    @Test fun warmupOnlyExerciseShowsAllThreeRequiredSetsWithItsActualTimeOrRepetitions() {
        val sid=UUID.randomUUID();val eid=UUID.randomUUID()
        var timed by mutableStateOf(true)
        compose.setContent {Language("pt-BR") {
            val prescription=if(timed)SetPrescription(minDurationSeconds=30,maxDurationSeconds=30)else SetPrescription(targetReps=10)
            val sets=List(3) {SetLog(UUID.nameUUIDFromBytes("warmup-$it".toByteArray()),eid,it,SetType.WARMUP,prescription,null,null,null,SetStatus.PENDING,null)}
            val exercise=ExerciseSession(eid,sid,null,null,"Preparação","",0,"",60,sets)
            ExerciseHeader(exercise,null,WeightUnit.KG,{},false,false,false,true,{}, {})
        }}
        compose.onNodeWithText("3").assertExists();compose.onNodeWithText("séries").assertExists()
        compose.onNodeWithText("30 s").assertExists()
        compose.runOnIdle {timed=false}
        compose.onNodeWithText("3").assertExists();compose.onNodeWithText("10").assertExists()
        compose.onNodeWithText("repetições").assertExists()
    }
}
