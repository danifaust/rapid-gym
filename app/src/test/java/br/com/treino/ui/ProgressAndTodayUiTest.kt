package br.com.treino.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.*
import br.com.treino.ui.guides.*
import br.com.treino.ui.history.ProgressScreen
import br.com.treino.ui.workout.*
import br.com.treino.ui.theme.TreinoTheme
import java.io.File
import java.time.Instant
import java.util.UUID
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=Application::class,qualifiers="pt-rBR-w360dp-h891dp")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProgressAndTodayUiTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private val exercise=builtInExercises().first { it.displayName=="Rosca Martelo" }
    private val at=Instant.parse("2026-11-20T12:00:00Z")
    private fun saved(weight:Double,date:Instant):WorkoutSession {
        val sid=UUID.randomUUID();val eid=UUID.randomUUID()
        val set=SetLog(UUID.randomUUID(),eid,0,SetType.WORKING,SetPrescription(targetReps=10),weight,10,null,SetStatus.COMPLETED,date.plusSeconds(10))
        return WorkoutSession(sid,null,"Treino A",date,date.plusSeconds(600),"",null,listOf(ExerciseSession(eid,sid,exercise.id,null,exercise.displayName,"dumbbell",0,"",60,listOf(set))))
    }
    private fun await(condition:()->Boolean) { compose.waitUntil(10000) { Shadows.shadowOf(Looper.getMainLooper()).idle();condition() } }
    private fun capture(name:String)=compose.runOnIdle {
        val root=ShadowDialog.getShownDialogs().lastOrNull { it.isShowing }?.window?.decorView ?: compose.activity.window.decorView
        val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888);root.draw(Canvas(bitmap))
        File("build/outputs/update-0.9.0/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) };bitmap.recycle()
    }
    @Test fun progressChartsRecordsAndWorkoutLinksWorkInDarkAndEnlargedLight() {
        val history=listOf(saved(10.0,at.minusSeconds(86400)),saved(11.0,at))
        var opened:UUID?=null;var large by mutableStateOf(false)
        compose.setContent {
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,if(large)2f else 1f)) {
                TreinoTheme(darkTheme=!large) { ProgressScreen(history,WeightUnit.KG,exercise.id,onBack={},onWorkout={opened=it}) }
            }
        }
        val chart = compose.onNodeWithTag("progress_chart").assertIsDisplayed()
        compose.onNodeWithText("+1 kg no período").assertExists()
        chart.performTouchInput { click(center.copy(x = width * .25f)) }
        assertEquals(history.first().id, opened)
        chart.performTouchInput { click(center.copy(x = width * .75f)) }
        assertEquals(history.last().id, opened)
        opened = null
        capture("progress-dark")
        compose.onNodeWithTag("progress_list").performScrollToNode(hasTestTag("progress_result_${history.last().id}"))
        compose.onNodeWithTag("progress_result_${history.last().id}").performClick()
        assertEquals(history.last().id,opened)
        compose.onNodeWithTag("progress_list").performScrollToIndex(0)
        compose.runOnIdle { large=true }
        compose.onNodeWithText("Rosca Martelo").assertExists();capture("progress-light-200")
        compose.onNodeWithTag("metric_VOLUME").performScrollTo().performClick()
        assertTrue(compose.onAllNodesWithText("110 kg").fetchSemanticsNodes().isNotEmpty())
    }
    @Test fun todayPickerClosesSearchFocusAndKeepsPermanentFlagOffUntilChosen() {
        var result:Triple<UUID,SessionExerciseAddition,Boolean>?=null
        compose.setContent { TreinoTheme(darkTheme=true) { AddTodayExerciseSheet(listOf(exercise),true,false,null,
            onSave={id,value,future->result=Triple(id,value,future)},onDismiss={}) } }
        compose.onNodeWithTag("today_search").performClick().performTextInput("martelo")
        compose.onNodeWithTag("today_search").performImeAction()
        compose.onNodeWithTag("today_search").assertIsNotFocused()
        compose.onNodeWithText("Rosca Martelo").performClick()
        compose.onNodeWithTag("today_save_template").performScrollTo().assertIsOff()
        compose.onNodeWithTag("confirm_today_exercise").performScrollTo().performClick()
        assertFalse(result!!.third);assertEquals(3,result!!.second.sets)
        compose.onNodeWithTag("today_save_template").performScrollTo().performClick().assertIsOn()
        capture("today-permanent")
        compose.onNodeWithTag("confirm_today_exercise").performScrollTo().performClick()
        assertTrue(result!!.third)
    }
    @Test fun treadmillDurationAcceptsMinutesAndMixedUnits() {
        val treadmill = builtInExercises().first { it.displayName == "Esteira" }
        var result: SessionExerciseAddition? = null
        compose.setContent {
            TreinoTheme(darkTheme = true) {
                AddTodayExerciseSheet(listOf(treadmill), true, false, null,
                    onSave = { _, addition, _ -> result = addition }, onDismiss = {})
            }
        }
        compose.onNodeWithText("Esteira").performClick()
        val minutes = compose.onNodeWithTag("today_duration_minutes")
        val add = compose.onNodeWithTag("confirm_today_exercise")
        minutes.assertTextContains("10").performTextReplacement("30")
        add.performScrollTo().performClick()
        assertEquals(1800, result?.prescription?.minDurationSeconds)

        compose.onNodeWithTag("today_duration_hours").performScrollTo().performTextInput("1")
        compose.onNodeWithTag("today_duration_seconds").performScrollTo().performTextInput("15")
        add.performScrollTo().performClick()
        assertEquals(5415, result?.prescription?.minDurationSeconds)
        assertEquals(5415, result?.prescription?.maxDurationSeconds)
    }

    @Test fun twoLineExerciseTitleKeepsBothActionsAtTheTop() {
        val block=saved(10.0,at).exercises.single().copy(exerciseNameSnapshot="Tríceps acima da cabeça na polia com corda")
        compose.setContent { TreinoTheme(darkTheme=true) {
            androidx.compose.material3.Surface {
                ExerciseHeader(block,null,WeightUnit.KG,{},true,false,false,true,{}, {})
            }
        } }
        val title=compose.onNodeWithTag("exercise_title_${block.id}",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        val guide=compose.onNodeWithTag("exercise_guide_${block.id}").fetchSemanticsNode().boundsInRoot
        val menu=compose.onNodeWithTag("exercise_menu_${block.id}").fetchSemanticsNode().boundsInRoot
        assertEquals(guide.top,menu.top,.1f)
        assertTrue(title.height>guide.height)
        assertTrue(guide.top<title.top+8f)
        capture("wrapped-exercise-title")
    }
    @Test fun correctedMachinesAndNewStaticStretchRenderTheirOwnOfflineFrames() {
        val catalog=GuideCatalog.load(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        val names=listOf("Leg Press Horizontal","Tríceps Máquina","Alongamento de quadríceps em pé","Alongamento de tríceps acima da cabeça","Tríceps acima da cabeça na polia com corda")
        var selected by mutableStateOf(0)
        compose.setContent { TreinoTheme(darkTheme=true) {
            val guide=catalog.entries.first { it.name==names[selected] }
            ExerciseGuideDialog(guide.name,guide,onDismiss={})
        } }
        names.forEachIndexed { index, name ->
            compose.runOnIdle { selected=index }
            val variant=catalog.entries.first { it.name==name }.variants.first()
            if(!variant.static) compose.onNodeWithText("Pausar").performScrollTo().performClick()
            await { compose.onAllNodesWithTag("guide_image_${variant.atlas.substringAfterLast('/')}_0").fetchSemanticsNodes().isNotEmpty() }
            capture("guide-${index}-frame-1")
            if(!variant.static) {
                compose.onNodeWithText("Próximo quadro").performScrollTo().performClick()
                await { compose.onAllNodesWithTag("guide_image_${variant.atlas.substringAfterLast('/')}_1").fetchSemanticsNodes().isNotEmpty() }
                capture("guide-${index}-frame-2")
            } else compose.onNodeWithText("Próximo quadro").assertDoesNotExist()
        }
    }
    @Test fun completionBadgeUsesReservedSpaceSoTheFieldsDoNotJump() {
        val saved=saved(11.0,at);val original=saved.exercises.single().sets.single()
        var complete by mutableStateOf(false)
        compose.setContent { TreinoTheme(darkTheme=true) {
            val set=original.copy(status=if(complete)SetStatus.COMPLETED else SetStatus.PENDING)
            val state=WorkoutUiState(session=saved,loading=false,achievements=if(complete)mapOf(set.id to SetAchievement(loadRecord=true,weightDeltaKg=1.0))else emptyMap())
            androidx.compose.material3.Surface { WorkoutSetRow(set,exercise.displayName,state,{},{_,_->},{complete=true},{},{},{}) }
        } }
        val before=compose.onNodeWithTag("weight_${original.id}").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("complete_${original.id}").performClick()
        compose.onNodeWithText("★ Recorde de carga · 11 kg").assertExists()
        assertEquals(before,compose.onNodeWithTag("weight_${original.id}").fetchSemanticsNode().boundsInRoot)
        capture("live-record")
    }
}
