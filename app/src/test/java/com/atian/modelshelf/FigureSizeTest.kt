package com.atian.modelshelf

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FigureSizeTest {
    @Test
    fun originalSizeCancelsMiniatureFitAndCanShrinkInSteps() {
        val miniature = FigureAppearance(scaleStep = 2)
        val fitScale = 0.21f
        val original = miniature.copy(originalPercent = 100)

        assertEquals(1.2f, miniature.renderScale(fitScale), 0.00001f)
        assertEquals(1f, fitScale * original.renderScale(fitScale), 0.00001f)
        val smaller = original.stepSize(-1)
        assertEquals(90, smaller.sizePercent)
        assertEquals(0.9f, fitScale * smaller.renderScale(fitScale), 0.00001f)
        assertEquals(10, generateSequence(original) { it.stepSize(-1) }.elementAt(12).sizePercent)
        assertEquals(original, original.stepSize(1))
        assertEquals(miniature, smaller.copy(originalPercent = null))
    }

    @Test
    fun originalExtentExpandsVolumeAndKeepsControlsInFront() {
        val extent = Vector3(0.694523f, 0.646002f, 1.018849f)
        val layout = FigureWindowLayout(placedVolume, placedControlsPosition, extent)

        assertTrue(layout.volume.x > extent.x)
        assertTrue(layout.volume.y > extent.y)
        assertTrue(layout.volume.z > extent.z)
        assertTrue(layout.controlsPosition.z > extent.z / 2)
        assertTrue(layout.controlsPosition.z < layout.volume.z / 2)
        assertEquals(placedVolume, FigureWindowLayout(placedVolume, placedControlsPosition, null).volume)
    }

    @Test
    fun floatingAddsRoomWithoutChangingTheScalePreference() {
        val motion = FigureMotion.fromSaved("FloatUp")
        val figure = FigureAppearance(scaleStep = 1, motion = motion)
        val layout = FigureWindowLayout(placedVolume, placedControlsPosition, null, motion)

        assertEquals(FigureMotion.Still, FigureMotion.fromSaved(null))
        assertEquals(FigureMotion.FloatUp, figure.stepSize(-1).motion)
        assertEquals(110, figure.sizePercent)
        assertEquals(placedVolume.y + 2 * FLOAT_RISE_METERS, layout.volume.y, 0.00001f)
    }

    @Test
    fun aManualTurnWrapsAcrossZeroAndPreservesAppearance() {
        val figure = FigureAppearance(scaleStep = 1, yawDegrees = 355f, motion = FigureMotion.FloatUp)
        assertEquals(5f, figure.turnedBy(10f).yawDegrees, 0.00001f)
        assertEquals(350f, figure.turnedBy(10f).turnedBy(-15f).yawDegrees, 0.00001f)
        assertEquals(figure.copy(yawDegrees = 5f), figure.turnedBy(10f))
    }
}
