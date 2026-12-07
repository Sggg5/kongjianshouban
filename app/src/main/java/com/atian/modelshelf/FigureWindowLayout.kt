package com.atian.modelshelf

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.resize.WindowContainerConstraintsScope

internal val studioVolume = Vector3(0.66f, 0.66f, 0.50f)
internal val placedVolume = Vector3(0.46f, 0.46f, 0.44f)
internal val studioControlsPosition = Vector3(0f, -0.216f, 0.205f)
internal val placedControlsPosition = Vector3(0f, -0.17f, 0.17f)

internal class FigureWindowLayout(
    defaultSize: Vector3,
    defaultControlsPosition: Vector3,
    originalExtent: Vector3?,
    motion: FigureMotion = FigureMotion.Still,
) {
    val controlsPosition = if (originalExtent == null) defaultControlsPosition else Vector3(
        0f,
        minOf(defaultControlsPosition.y, 0.04f - originalExtent.y / 2f - 0.075f),
        maxOf(defaultControlsPosition.z, originalExtent.z / 2f + 0.035f),
    )

    val volume: Vector3
    init {
        val base = if (originalExtent == null) defaultSize else Vector3(
            maxOf(defaultSize.x, originalExtent.x + 0.08f),
            maxOf(defaultSize.y, originalExtent.y + 0.10f, 2f * (-controlsPosition.y + 0.065f)),
            maxOf(defaultSize.z, 2f * (controlsPosition.z + 0.035f)),
        )
        volume = if (motion == FigureMotion.FloatUp) Vector3(base.x, base.y + 2 * FLOAT_RISE_METERS, base.z) else base
    }
}

@Composable
internal fun WindowContainerConstraintsScope.figureWindowConstraints(size: Vector3): Modifier {
    val converter = LocalPhysicalLengthConverter.current
    return Modifier.windowConstraints(
        width = converter.lengthToDp(size.x, LengthUnit.Meters),
        height = converter.lengthToDp(size.y, LengthUnit.Meters),
        depth = converter.lengthToDp(size.z, LengthUnit.Meters),
    )
}
