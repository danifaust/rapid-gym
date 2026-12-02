package br.com.treino.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.unit.Density
import br.com.treino.domain.model.*
import br.com.treino.ui.theme.TreinoTheme
import br.com.treino.ui.workout.*
import java.io.File
import java.time.Instant
import java.util.UUID
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=Application::class,qualifiers="pt-rBR-w360dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class WorkoutOrderUiTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private fun session(count: Int=3):WorkoutSession {
        val sid=UUID.randomUUID();val at=Instant.parse("2026-11-25T12:00:00Z")
        val exercises=List(count) {index->
            val eid=UUID.randomUUID()
            ExerciseSession(eid,sid,null,null,"Exercício ${index+1}","",index,"Nota $index",60,
                listOf(SetLog(UUID.randomUUID(),eid,0,SetType.WORKING,SetPrescription(targetReps=10),10.0,10,null,SetStatus.COMPLETED,at)))
        }
        return WorkoutSession(sid,null,"Treino A",at,null,"",at.plusSeconds(60),exercises)
    }
    private fun capture(name:String)=compose.runOnIdle {
        val root=ShadowDialog.getShownDialogs().lastOrNull {it.isShowing}?.window?.decorView ?:compose.activity.window.decorView
        val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888);root.draw(Canvas(bitmap))
        File("build/outputs/update-0.11.0/$name.png").apply {parentFile!!.mkdirs()}.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }
    @Test fun repeatedArrowsPreviewTheWholeOrderAndCancelWritesNothing() {
        val original=session();var shown by mutableStateOf(true);var writes=0
        compose.setContent {TreinoTheme(true) {if(shown)WorkoutOrderSheet(original,false,null,null,
            onSave={_,_->writes++},onDismiss={shown=false},onApplied={_,_->})}}
        val first=original.exercises.first().id
        compose.onNodeWithTag("order_up_$first").assertIsNotEnabled()
        repeat(2) {compose.onNodeWithTag("order_down_$first").performClick()}
        compose.onNodeWithTag("order_down_$first").assertIsNotEnabled()
        assertEquals(0,writes)
        capture("order-preview")
        compose.onNodeWithText("Cancelar").performClick()
        assertFalse(shown);assertEquals(0,writes)
        assertEquals(listOf(0,1,2),original.exercises.map {it.orderIndex})
    }
    @Test fun saveSubmitsOneImmutableOrderAndWaitsForItsOwnAcknowledgement() {
        val original=session();var token by mutableStateOf<UUID?>(null);var calls=0
        var applied:List<UUID>?=null;var submitted:List<UUID>?=null;var anchor:UUID?=null
        compose.setContent {TreinoTheme(true) {WorkoutOrderSheet(original,false,token,null,
            onSave={ids,t->submitted=ids;token=t;calls++},onDismiss={},onApplied={ids,id->applied=ids;anchor=id})}}
        val first=original.exercises.first().id
        repeat(2) {compose.onNodeWithTag("order_down_$first").performClick()}
        compose.onNodeWithTag("save_workout_order").performClick()
        compose.waitForIdle()
        assertEquals(1,calls)
        assertEquals(original.exercises.drop(1).map {it.id}+first,submitted)
        assertEquals(submitted,applied);assertEquals(first,anchor)
        assertTrue(original.exercises.all {it.sets.single().status==SetStatus.COMPLETED})
    }
    @Test fun openingFromAnExerciseStartsAtThatExerciseInALongWorkout() {
        val original=session(12);val selected=original.exercises.last().id
        compose.setContent {TreinoTheme(true) {WorkoutOrderSheet(original,false,null,null,
            onSave={_,_->},onDismiss={},onApplied={_,_->},initialId=selected)}}
        compose.onNodeWithTag("order_row_$selected").assertIsDisplayed()
        compose.onNodeWithTag("order_up_$selected").performClick()
        compose.onNodeWithTag("order_down_$selected").assertIsEnabled()
    }
    @Test fun recreationKeepsThePreviewAndNeverRestoresAnUnfinishableSavingState() {
        val original=session();var calls=0
        val restoration=StateRestorationTester(compose)
        restoration.setContent {TreinoTheme(true) {WorkoutOrderSheet(original,false,null,null,
            onSave={_,_->calls++},onDismiss={},onApplied={_,_->})}}
        val first=original.exercises.first().id
        repeat(2) {compose.onNodeWithTag("order_down_$first").performClick()}
        compose.onNodeWithTag("save_workout_order").performClick()
        compose.onNodeWithTag("save_workout_order").assertIsNotEnabled()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("save_workout_order").assertIsEnabled()
        compose.onNodeWithTag("order_down_$first").assertIsNotEnabled()
        assertEquals(1,calls)
    }
    @Test fun handleDragAndLargeFontArrowTargetsRemainUsable() {
        var items by mutableStateOf(session().exercises)
        var large by mutableStateOf(false)
        compose.setContent {
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,if(large)2f else 1f)) {
                TreinoTheme(true) {Surface {WorkoutOrderList(items,true,
                    name={if(large)it.exerciseNameSnapshot+" com nome longo para conferir a leitura" else it.exerciseNameSnapshot},
                    onMove={from,to->items=items.toMutableList().apply {add(to,removeAt(from))}},modifier=Modifier.fillMaxSize())}}
            }
        }
        val first=items.first().id
        val initial=compose.onNodeWithTag("order_row_$first").fetchSemanticsNode().boundsInRoot
        val last=compose.onNodeWithTag("order_row_${items.last().id}").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("order_drag_$first").performTouchInput {down(center)}
        compose.onNodeWithTag("order_drag_$first").performTouchInput {moveBy(Offset(0f,last.center.y-initial.center.y),delayMillis=300)}
        compose.onNodeWithTag("order_drag_$first").performTouchInput {up()}
        assertEquals(first,items.last().id)
        compose.runOnIdle {large=true}
        val up=compose.onNodeWithTag("order_up_$first").fetchSemanticsNode().boundsInRoot
        assertTrue(up.width>=48f && up.height>=48f)
        compose.onNodeWithTag("order_up_$first").performClick()
        assertEquals(first,items[1].id)
        capture("order-font-200")
    }
}
