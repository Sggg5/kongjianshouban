package com.atian.modelshelf

import android.os.Bundle
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.util.Log
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.LocalWindowContainerParamsUpdater
import com.pico.spatial.ui.platform.containers.WindowContainerParamsUpdater
import com.pico.spatial.ui.platform.containers.WindowContainerScope
import com.pico.spatial.ui.platform.LocalSpatialContainerStateManager
import com.pico.spatial.ui.platform.resize.VolumeBasePanelType
import kotlinx.coroutines.CancellationException

internal const val PLACED_MODEL_WINDOW = "PlacedModel"

internal fun placementArguments(model: ShelfModel, appearance: FigureAppearance) = Bundle().apply {
    putString("modelId", model.id)
    putInt("scaleStep", appearance.scaleStep)
    putFloat("yawDegrees", appearance.yawDegrees)
    appearance.originalPercent?.let { putInt("originalPercent", it) }
    putString("motion", appearance.motion.name)
}

@Composable
internal fun WindowContainerScope.PlacedModelWindow(arguments: Bundle?) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val navigator = LocalSpatialNavigator.current
    val updater = LocalWindowContainerParamsUpdater.current
    val containerState = LocalSpatialContainerStateManager.current
    val sighted by containerState.isSighted
    val focused by containerState.isFocused
    val library = remember { ModelLibrary(context.applicationContext) }
    val modelId = arguments?.getString("modelId") ?: builtInFigure.id
    val model = remember(modelId) { library.models().firstOrNull { it.id == modelId } }
    var appearance by remember(arguments) {
        mutableStateOf(
            FigureAppearance(
                scaleStep = (arguments?.getInt("scaleStep") ?: 0)
                    .coerceIn(MIN_FIGURE_SCALE_STEP, MAX_FIGURE_SCALE_STEP),
                yawDegrees = arguments?.getFloat("yawDegrees", arguments.getInt("angleStep") * 30f) ?: 0f,
                originalPercent = arguments?.takeIf { it.containsKey("originalPercent") }
                    ?.getInt("originalPercent")?.coerceIn(10, 100),
                motion = FigureMotion.fromSaved(arguments?.getString("motion")),
            ),
        )
    }
    var scene by remember { mutableStateOf<ShelfScene?>(null) }
    val layout = FigureWindowLayout(placedVolume, placedControlsPosition, scene?.originalExtent(appearance), appearance.motion)
    var error by remember { mutableStateOf<String?>(null) }
    val controls = rememberExhibitControls()
    var resumeCount by remember { mutableIntStateOf(0) }
    val panelBinding = remember { PlacedControlBinding() }
    val showControls = focused && (controls.visible || error != null)

    DisposableEffect(lifecycle) {
        val listener = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeCount++
        }
        lifecycle.addObserver(listener)
        onDispose { lifecycle.removeObserver(listener) }
    }

    DisposableEffect(scene) {
        val active = scene
        onDispose { active?.close() }
    }

    LaunchedEffect(updater, resumeCount) {
        activity?.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        val background = updater.toggleMaterialBackground(false)
        val base = updater.setVolumeBasePanelType(VolumeBasePanelType.None)
        if (background is WindowContainerParamsUpdater.UpdateResult.Failure) {
            Log.w("ModelShelf", "Could not clear floating window background (${background.code}): ${background.reason}")
        }
        if (base is WindowContainerParamsUpdater.UpdateResult.Failure) {
            Log.w("ModelShelf", "Could not hide floating window base (${base.code}): ${base.reason}")
        }
    }

    LaunchedEffect(focused) {
        if (!focused) controls.hide()
    }

    LaunchedEffect(scene) {
        val active = scene ?: return@LaunchedEffect
        if (model == null) {
            error = "模型已移出展柜"
            return@LaunchedEffect
        }
        try {
            active.show(model, library, appearance)
            error = null
        } catch (error: CancellationException) {
            throw error
        } catch (failure: Exception) {
            Log.w("ModelShelf", "Placed model could not be rendered", failure)
            error = "无法显示模型"
        }
    }

    LaunchedEffect(scene, appearance, sighted) {
        scene?.updateAppearance(appearance, sighted)
    }

    SpatialView(
        modifier = figureWindowConstraints(layout.volume)
            .fillMaxSize()
            .onExhibitInteraction(
                onTap = { controls.reveal() },
                onTurn = { degrees ->
                    scene?.let { active ->
                        controls.hide()
                        appearance = active.turn(appearance, degrees)
                    }
                },
            ),
        initial = { content, _ -> scene = ShelfScene(content) },
        update = { content, attachments ->
            panelBinding.update(
                content,
                if (showControls) attachments.entity("placedControls") else null,
                layout.controlsPosition,
            )
        },
        attachments = {
            if (showControls) {
                AttachmentPanel(
                    "placedControls", alignment = AttachmentPanelComponent.Alignment.CENTER,
                    style = exhibitGlass,
                ) {
                    ExhibitGlassPanel(Modifier.width(304.dp), controls) {
                        val status = error
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            if (status == null) ExhibitOptionButtons(controls)
                            ExhibitButton("收回", hint = "关闭这个手办浮窗") { navigator.closeWindowContainer() }
                        }
                        if (status == null) {
                            ExhibitOptionContent(controls.option, appearance) { appearance = it }
                        } else {
                            Text(status, color = exhibitMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        },
    )
}

private class PlacedControlBinding {
    private var panel: Entity? = null

    fun update(content: SpatialViewContent, next: Entity?, position: Vector3) {
        if (panel != next) {
            content.showExhibitPanel(panel, false, Vector3.ZERO)
            panel = next
        }
        content.showExhibitPanel(next, true, position)
    }
}
