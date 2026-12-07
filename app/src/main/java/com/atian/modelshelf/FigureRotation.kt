package com.atian.modelshelf

import com.pico.spatial.core.math.Quat
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2

private const val DEGREES_PER_DP = 0.65f
private const val MAX_DEGREES_PER_SECOND = 120f
private const val MAX_VALID_SAMPLE_DP = 96f

internal class FigureTurnFilter {
    private var velocity = 0f

    fun reset() {
        velocity = 0f
    }

    fun turn(horizontalDp: Float, elapsedMillis: Long): Float {
        if (!horizontalDp.isFinite() || abs(horizontalDp) > MAX_VALID_SAMPLE_DP ||
            horizontalDp == 0f || elapsedMillis <= 0
        ) {
            reset()
            return 0f
        }

        val stepMillis = elapsedMillis.coerceAtMost(32).toFloat()
        val targetVelocity = (horizontalDp * DEGREES_PER_DP * 1000f / stepMillis)
            .coerceIn(-MAX_DEGREES_PER_SECOND, MAX_DEGREES_PER_SECOND)
        if (elapsedMillis > 80 || velocity * targetVelocity < 0f) reset()
        val weight = stepMillis / (stepMillis + 24f)
        velocity += weight * (targetVelocity - velocity)
        return velocity * stepMillis / 1000f
    }
}

// The figure only rotates around its vertical axis, so read that rotation
// directly from the quaternion to avoid Euler-angle flips at the side views.
internal fun figureYawDegrees(rotation: Quat): Float =
    (atan2(rotation.y, rotation.w) * (360 / PI).toFloat()).mod(360f)
