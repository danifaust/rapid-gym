package br.com.treino.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import br.com.treino.ui.guides.*
import br.com.treino.ui.theme.TreinoTheme
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.*

/** Android frame renderer in its thumbnail mode: paired viewports with bounded gallery memory. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=Application::class,qualifiers="pt-rBR-w720dp-h1600dp")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReferenceSheetsArtUiTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    @Test fun allReferenceMovementsRenderTheirOfflineFramesWithoutNeighbouringRows() {
        val guides=GuideCatalog.load(ApplicationProvider.getApplicationContext()).entries.drop(84)
        assertEquals(19,guides.size)
        var first by mutableIntStateOf(0)
        compose.setContent { TreinoTheme(darkTheme=true) {
            Surface { Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                guides.drop(first).take(7).forEach { guide -> key(guide.id) {
                    Text(guide.name,style=MaterialTheme.typography.titleSmall)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        (0..1).forEach { frame -> ExerciseGuideFrame(guide.variants.first(),frame,
                            Modifier.weight(1f).height(168.dp).testTag("reference_${guide.id}_$frame"),thumbnail=true) }
                    }
                } }
            } }
        } }
        (0 until (guides.size+6)/7).forEach { page ->
            compose.runOnIdle { first=page*7 }
            guides.drop(page*7).take(7).forEach { guide -> (0..1).forEach { frame ->
                val tag="guide_image_${guide.variants.first().atlas.substringAfterLast('/')}_$frame"
                val image=hasTestTag(tag) and hasAnyAncestor(hasTestTag("reference_${guide.id}_$frame"))
                compose.waitUntil(10000) { Shadows.shadowOf(Looper.getMainLooper()).idle()
                    compose.onAllNodes(image,useUnmergedTree=true).fetchSemanticsNodes().size==1 }
            } }
            // Bitmap decoding changes semantics before every native display list has drawn.
            compose.mainClock.advanceTimeBy(64)
            compose.waitForIdle()
            val bounds=guides.drop(page*7).take(7).flatMap { guide -> (0..1).map { frame ->
                compose.onNodeWithTag("reference_${guide.id}_$frame").fetchSemanticsNode().boundsInRoot
            } }
            compose.runOnIdle {
                val root=compose.activity.window.decorView
                val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888);root.draw(Canvas(bitmap))
                bounds.forEachIndexed { index, rect ->
                    var bright=0
                    for(y in (rect.top.toInt()+4) until (rect.bottom.toInt()-4))
                        for(x in (rect.left.toInt()+4) until (rect.right.toInt()-4)) {
                            val pixel=bitmap.getPixel(x,y)
                            if(maxOf(android.graphics.Color.red(pixel),android.graphics.Color.green(pixel),android.graphics.Color.blue(pixel))>105)bright++
                        }
                    assertTrue("Page $page frame $index must actually draw, not only load",bright>30)
                }
                val output=File("build/outputs/reference-sheets-0.10.1/frames-${page+1}.png").apply { parentFile!!.mkdirs() }
                output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) };bitmap.recycle()
            }
        }
    }
    @Test fun correctedSeatedCurlAndExactAbcdVariantsRenderAllSixNativeFrames() {
        val catalog=GuideCatalog.load(ApplicationProvider.getApplicationContext())
        val guides=listOf(catalog.entries[17],catalog.entries[101],catalog.entries[102])
        assertNotEquals("exercise_guides/anatomy/atlas-08.png",guides.first().variants.first().atlas)
        assertTrue(guides.first().variants.first().steps.any {it.contains("atrás")})
        compose.setContent {TreinoTheme(true) {Surface {Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            guides.forEach {guide->
                Text(guide.name,style=MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    (0..1).forEach {frame->ExerciseGuideFrame(guide.variants.first(),frame,Modifier.weight(1f).height(240.dp).testTag("fixed_${guide.id}_$frame"),thumbnail=false)}
                }
            }
        }}}}
        guides.forEach {guide->(0..1).forEach {frame->
            val matcher=hasTestTag("guide_image_${guide.variants.first().atlas.substringAfterLast('/')}_$frame") and hasAnyAncestor(hasTestTag("fixed_${guide.id}_$frame"))
            compose.waitUntil(10000) {Shadows.shadowOf(Looper.getMainLooper()).idle();compose.onAllNodes(matcher,useUnmergedTree=true).fetchSemanticsNodes().size==1}
        }}
        compose.mainClock.advanceTimeBy(64);compose.waitForIdle()
        val bounds=guides.flatMap {guide->(0..1).map {frame->compose.onNodeWithTag("fixed_${guide.id}_$frame").fetchSemanticsNode().boundsInRoot}}
        compose.runOnIdle {
            val root=compose.activity.window.decorView
            val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888);root.draw(Canvas(bitmap))
            bounds.forEach {rect->
                var bright=0
                for(y in (rect.top.toInt()+4) until (rect.bottom.toInt()-4))for(x in (rect.left.toInt()+4) until (rect.right.toInt()-4)) {
                    val pixel=bitmap.getPixel(x,y)
                    if(maxOf(android.graphics.Color.red(pixel),android.graphics.Color.green(pixel),android.graphics.Color.blue(pixel))>105)bright++
                }
                assertTrue(bright>30)
            }
            File("build/outputs/update-0.11.0/exercise-frames.png").apply {parentFile!!.mkdirs()}.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
        }
    }
}
