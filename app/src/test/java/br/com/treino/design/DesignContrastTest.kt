package br.com.treino.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import br.com.treino.ui.theme.*
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignContrastTest {
    private fun contrast(a: Color, b: Color): Double {
        val first = a.luminance().toDouble(); val second = b.luminance().toDouble()
        return (maxOf(first, second) + 0.05) / (minOf(first, second) + 0.05)
    }
    @Test fun textAndInputBoundariesMeetContrastTargetsInBothThemes() {
        listOf(TreinoLightColors, TreinoDarkColors).forEach { c ->
            listOf(c.onPrimary to c.primary, c.onPrimaryContainer to c.primaryContainer,
                c.onSurface to c.surface, c.onBackground to c.background,
                c.onSurfaceVariant to c.background, c.onSurfaceVariant to c.surfaceContainerHigh,
                c.onErrorContainer to c.errorContainer, c.error to c.surface,
                c.inversePrimary to c.inverseSurface, c.inverseOnSurface to c.inverseSurface).forEach { (ink, background) ->
                assertTrue("Text contrast ${contrast(ink, background)}", contrast(ink, background) >= 4.5)
            }
            assertTrue("Input boundary", contrast(c.outline, c.surface) >= 3.0)
        }
    }
    @Test fun completedAndRestLabelsRemainReadableOnTheirSemanticSurfaces() {
        listOf(TreinoLightTraining, TreinoDarkTraining).forEach {
            assertTrue(contrast(it.completed, it.completedContainer) >= 4.5)
            assertTrue(contrast(it.rest, it.restContainer) >= 4.5)
        }
    }
}
