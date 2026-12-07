package com.atian.modelshelf

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.AttachmentPanelStyle
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialPointerEvent
import com.pico.spatial.ui.foundation.tooltip
import com.pico.spatial.ui.platform.Material
import com.pico.spatial.ui.platform.MaterialHighlight
import kotlinx.coroutines.delay
import kotlin.math.abs

internal const val MODEL_HIT_PREFIX = "exhibit-control:"
internal val exhibitInk = Color(0xFF151719)
internal val exhibitMuted = Color(0xFF373B40)
internal val exhibitGlass = AttachmentPanelStyle(
    backgroundMaterial = Material.Thick,
    cornerRadius = 80.dp,
    highlight = MaterialHighlight.Hidden,
)

internal fun SpatialViewContent.showExhibitPanel(panel: Entity?, visible: Boolean, at: Vector3) {
    if (panel == null) return
    val attached = panel in entities
    if (visible) {
        panel.components[TransformComponent::class.java]?.setPosition(at)
        if (!attached) addEntity(panel)
    } else if (attached) {
        removeEntity(panel)
    }
}

internal enum class ExhibitOption(val label: String, val hint: String) {
    Size("大小", "缩放或恢复原始大小"),
    Motion("动作", "静止、旋转或浮动"),
}

internal class ExhibitControls {
    var visible by mutableStateOf(false)
        private set
    var revision by mutableIntStateOf(0)
        private set
    var option by mutableStateOf<ExhibitOption?>(null)
        private set
    var hovering by mutableStateOf(false)
        private set

    fun reveal() {
        visible = true
        refresh()
    }

    fun refresh() { revision++ }

    fun updateHover(isHovering: Boolean) {
        hovering = isHovering
    }


    fun toggle(next: ExhibitOption) {
        option = if (option == next) null else next
        refresh()
    }

    fun hide() {
        visible = false
        option = null
        hovering = false
    }
}

@Composable
internal fun rememberExhibitControls(blocked: Boolean = false): ExhibitControls {
    val controls = remember { ExhibitControls() }
    LaunchedEffect(controls.visible, controls.revision, controls.hovering, blocked) {
        if (controls.visible && !controls.hovering && !blocked) {
            delay(5_000)
            controls.hide()
        }
    }
    return controls
}

@Composable
internal fun Modifier.onExhibitInteraction(
    onTap: () -> Unit,
    onTurn: (Float) -> Unit,
    onTurnEnd: () -> Unit = {},
): Modifier {
    val context = LocalContext.current
    val tap by rememberUpdatedState(onTap)
    val turn by rememberUpdatedState(onTurn)
    val finish by rememberUpdatedState(onTurnEnd)
    return pointerInput(context) {
        val slop = viewConfiguration.touchSlop
        val turnFilter = FigureTurnFilter()
        var pointer: PointerId? = null
        var startX = 0f
        var startY = 0f
        var lastX = 0f
        var lastTime = 0L
        var moved = false
        var rotated = false
        detectSpatialPointerEvent(
            context = context,
            targetedToEntity = TargetEntity.any { it.getName().startsWith(MODEL_HIT_PREFIX) },
        ) { events ->
            if (pointer == null) {
                events.firstOrNull { it.isDownEvent() }?.let { event ->
                    pointer = event.pointerId
                    startX = event.x
                    startY = event.y
                    lastX = startX
                    lastTime = event.uptimeMillis
                    turnFilter.reset()
                    moved = false
                    rotated = false
                }
            } else {
                events.firstOrNull { it.pointerId == pointer }?.let { event ->
                    if (!event.pressed) {
                        if (rotated) finish()
                        if (!moved && event.isUpEvent()) tap()
                        pointer = null
                    } else {
                        if (event.x.isFinite()) {
                            val dx = event.x - lastX
                            val elapsed = event.uptimeMillis - lastTime
                            lastX = event.x
                            lastTime = event.uptimeMillis
                            moved = moved || abs(event.x - startX) > slop || abs(event.y - startY) > slop
                            if (moved) {
                                val degrees = turnFilter.turn(dx.toDp().value, elapsed)
                                if (degrees != 0f) {
                                    turn(degrees)
                                    rotated = true
                                }
                            }
                        }
                    }
                }
            }
            events.isNotEmpty()
        }
    }
}

@Composable
internal fun ExhibitGlassPanel(
    modifier: Modifier,
    controls: ExhibitControls,
    content: @Composable ColumnScope.() -> Unit,
) {
    DisposableEffect(controls) {
        onDispose { controls.updateHover(false) }
    }
    val activityTracking = Modifier.pointerInput(controls) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.any { it.pressed && !it.previousPressed }) controls.refresh()
                when (event.type) {
                    PointerEventType.Enter -> if (controls.visible) controls.updateHover(true)
                    PointerEventType.Exit -> controls.updateHover(false)
                }
            }
        }
    }
    Column(
        modifier.clip(CircleShape).background(Color(0xC4F5F6F8)).then(activityTracking)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

@Composable
internal fun ExhibitButton(
    label: String,
    enabled: Boolean = true,
    active: Boolean = false,
    description: String? = null,
    hint: String? = description,
    action: () -> Unit,
) {
    val semantics = if (description == null) Modifier else Modifier.semantics { contentDescription = description }
    val modifier = if (hint == null) semantics else semantics.tooltip(text = hint)
    Button(
        onClick = action,
        modifier = modifier,
        enabled = enabled,
        size = ButtonDefaults.buttonSize(minWidth = 36.dp, minHeight = 36.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (active) Color(0xCCFFFFFF) else Color(0x23929BA7),
            contentColor = exhibitInk,
        ),
    ) {
        Text(label, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
internal fun ExhibitOptionButtons(controls: ExhibitControls, enabled: Boolean = true) {
    ExhibitOption.entries.forEach { option ->
        ExhibitButton(option.label, enabled = enabled, active = controls.option == option, hint = option.hint) {
            controls.toggle(option)
        }
    }
}

@Composable
internal fun ExhibitOptionContent(
    option: ExhibitOption?,
    appearance: FigureAppearance,
    onChange: (FigureAppearance) -> Unit,
) {
    when (option) {
        ExhibitOption.Size -> FigureScaleButtons(appearance, onChange)
        ExhibitOption.Motion -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FigureMotion.entries.forEach { motion ->
                ExhibitButton(motion.label, active = motion == appearance.motion) {
                    onChange(appearance.copy(motion = motion))
                }
            }
        }
        null -> Unit
    }
}

@Composable
private fun FigureScaleButtons(
    appearance: FigureAppearance,
    onChange: (FigureAppearance) -> Unit,
) {
    val original = appearance.originalPercent != null
    val smaller = appearance.stepSize(-1)
    val larger = appearance.stepSize(1)
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        ExhibitButton("−", enabled = smaller != appearance, description = "缩小") { onChange(smaller) }
        Text(
            "${if (original) "原始" else "手办"} ${appearance.sizePercent}%",
            color = exhibitInk,
            fontSize = 13.sp,
        )
        ExhibitButton("+", enabled = larger != appearance, description = "放大") { onChange(larger) }
        ExhibitButton(
            if (original) "小手办" else "原始大小",
            hint = if (original) "恢复手办尺寸" else "按模型的原始尺寸显示",
        ) {
            onChange(appearance.copy(originalPercent = if (original) null else 100))
        }
    }
}
