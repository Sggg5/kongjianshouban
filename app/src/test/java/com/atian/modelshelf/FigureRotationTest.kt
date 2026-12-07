package com.atian.modelshelf

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FigureRotationTest {
    @Test
    fun ignoresTrackingJumpsAndCapsFastTurns() {
        val filter = FigureTurnFilter()
        assertEquals(0f, filter.turn(500f, 16), 0f)
        repeat(12) {
            val degrees = filter.turn(70f, 16)
            assertTrue(degrees > 0f && degrees <= 1.92f)
        }
        assertTrue(filter.turn(50f, 500) <= 3.84f)
    }

    @Test
    fun followsTheNewDirectionAndDoesNotDriftWhileStationary() {
        val filter = FigureTurnFilter()
        assertTrue(filter.turn(5f, 16) > 0f)
        assertTrue(filter.turn(-5f, 16) < 0f)
        assertEquals(0f, filter.turn(0f, 16), 0f)
    }

    @Test
    fun spinHandoffReadsTheDisplayedYawAtSideAndRearViews() {
        for (degrees in listOf(89f, 91f, 179f, 181f, 270f, 359f)) {
            val rotation = Quat(Vector3(0f, 1f, 0f), (degrees * PI / 180).toFloat())
            assertEquals(degrees, figureYawDegrees(rotation), 0.001f)
        }
    }
}
