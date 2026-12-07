package com.atian.modelshelf

import android.content.ActivityNotFoundException
import android.content.Intent
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.platform.LocalSpatialContainerStateManager
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.WindowContainerScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.util.UUID

@Composable
internal fun WindowContainerScope.ShelfStudio() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val navigator = LocalSpatialNavigator.current
    val library = remember { ModelLibrary(context.applicationContext) }
    var guideSeen by remember(library) { mutableStateOf(library.hasSeenQuickGuide()) }
    var models by remember { mutableStateOf(library.models()) }
    var selectedId by remember { mutableStateOf(library.selection()) }
    var importing by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val containerState = LocalSpatialContainerStateManager.current
    val focused by containerState.isFocused
    val sighted by containerState.isSighted
    val selected = models.firstOrNull { it.id == selectedId } ?: builtInFigure
    val index = models.indexOf(selected)
    var previewAttempt by remember(selected) { mutableIntStateOf(0) }
    var scene by remember(previewAttempt) { mutableStateOf<ShelfScene?>(null) }
    var appearance by remember(selected) { mutableStateOf(library.appearance(selected)) }
    val layout = FigureWindowLayout(studioVolume, studioControlsPosition, scene?.originalExtent(appearance), appearance.motion)
    var previewLoading by remember(scene, selected, previewAttempt) { mutableStateOf(true) }
    var previewError by remember(scene, selected, previewAttempt) { mutableStateOf<String?>(null) }
    val controls = rememberExhibitControls(blocked = importing || pickerOpen || previewLoading)
    val status = when {
        importing -> "正在导入…"
        pickerOpen -> "正在打开系统文件…"
        notice != null -> notice
        previewError != null -> previewError
        previewLoading -> "正在加载手办…"
        else -> null
    }
    val showQuickGuide = !guideSeen && focused && scene != null && status == null

    fun finishQuickGuide() {
        if (!guideSeen) {
            library.finishQuickGuide()
            guideSeen = true
        }
    }

    DisposableEffect(scene) {
        val active = scene
        onDispose { active?.close() }
    }

    LaunchedEffect(scene, selected, previewAttempt, lifecycle) {
        val active = scene ?: return@LaunchedEffect
        try {
            combine(lifecycle.currentStateFlow, snapshotFlow { pickerOpen || importing }) { state, busy ->
                state.isAtLeast(Lifecycle.State.STARTED) && !busy
            }.first { it }
            withFrameNanos { }
            active.show(selected, library, appearance, waitForVisualBounds = true)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("ModelShelf", "Preview could not display ${selected.id} (attempt ${previewAttempt + 1})", error)
            if (previewAttempt == 0) {
                // The default window can still be coming back from the system picker.
                delay(250)
                previewAttempt++
            } else {
                previewError = "无法显示手办预览"
            }
        } finally {
            previewLoading = false
        }
    }

    LaunchedEffect(scene, appearance, sighted) {
        scene?.updateAppearance(appearance, sighted)
    }

    LaunchedEffect(focused) {
        if (!focused) controls.hide()
    }

    fun select(model: ShelfModel) {
        selectedId = model.id
        library.select(model)
        notice = null
    }

    fun place(model: ShelfModel, size: FigureAppearance = library.appearance(model)) {
        try {
            navigator.openWindowContainer(
                PLACED_MODEL_WINDOW, UUID.randomUUID().toString(),
                placementArguments(model, size),
            )
            notice = null
        } catch (error: Exception) {
            Log.w("ModelShelf", "Could not open figurine window", error)
            notice = "无法打开手办浮窗"
        }
    }

    val pickerResult by systemFileResult.collectAsState()
    LaunchedEffect(pickerResult) {
        val result = pickerResult ?: return@LaunchedEffect
        if (systemFileResult.compareAndSet(result, null)) {
            pickerOpen = false
            models = library.models()
            result.models.lastOrNull()?.let(::select)
            notice = result.message
        }
    }

    LaunchedEffect(Unit) {
        incomingModel.collect { request ->
            if (request == null || !incomingModel.compareAndSet(request, null)) return@collect
            importing = true
            notice = null
            try {
                val model = library.import(request.uri)
                models = library.models()
                select(model)
                if (request.placeOnOpen) place(model)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w("ModelShelf", "Could not import figurine", error)
                notice = (error as? ModelImportException)?.message ?: "无法导入手办"
            } finally {
                importing = false
            }
        }
    }

    key(previewAttempt) {
        SpatialView(
            modifier = figureWindowConstraints(layout.volume)
                .fillMaxSize()
                .onExhibitInteraction(
                    onTap = {
                        finishQuickGuide()
                        controls.reveal()
                    },
                    onTurn = { degrees ->
                        scene?.let { active ->
                            finishQuickGuide()
                            controls.hide()
                            appearance = active.turn(appearance, degrees)
                        }
                    },
                    onTurnEnd = { library.saveAppearance(selected, appearance) },
                ),
            initial = { content, _ -> scene = ShelfScene(content) },
            update = { content, attachments ->
                content.showExhibitPanel(
                    attachments.entity("studioControls"),
                    showQuickGuide || controls.visible || status != null,
                    layout.controlsPosition,
                )
            },
            attachments = {
                AttachmentPanel(
                    "studioControls", alignment = AttachmentPanelComponent.Alignment.CENTER, style = exhibitGlass,
                ) {
                    ExhibitGlassPanel(Modifier.width(336.dp), controls) {
                        if (showQuickGuide) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("点手办打开菜单\n按住左右拖动旋转", Modifier.weight(1f), color = exhibitInk, fontSize = 13.sp)
                                ExhibitButton("知道了", active = true) { finishQuickGuide() }
                            }
                            return@ExhibitGlassPanel
                        }
                        val ready = !previewLoading && previewError == null && !importing && !pickerOpen
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                selected.name, modifier = Modifier.weight(1f), color = exhibitInk,
                                fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            if (models.size > 1) {
                                ExhibitButton("‹", enabled = index > 0 && !importing, description = "上一件") {
                                    select(models[index - 1])
                                }
                                ExhibitButton("›", enabled = index < models.lastIndex && !importing, description = "下一件") {
                                    select(models[index + 1])
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            ExhibitButton("导入", enabled = !importing && !pickerOpen, hint = "从系统文件中选取 GLB") {
                                notice = null
                                try {
                                    context.startActivity(
                                        Intent(context, SystemFileActivity::class.java)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                    pickerOpen = true
                                } catch (_: ActivityNotFoundException) {
                                    notice = "无法打开系统文件"
                                } catch (_: SecurityException) {
                                    notice = "无法打开系统文件"
                                }
                            }
                            ExhibitOptionButtons(controls, enabled = ready)
                            ExhibitButton(
                                "摆到桌面", enabled = !importing && !pickerOpen && !previewLoading,
                                active = true, hint = "在共享空间打开手办浮窗",
                            ) {
                                place(selected, appearance)
                            }
                        }
                        if (ready) {
                            ExhibitOptionContent(controls.option, appearance) { updated ->
                                library.saveAppearance(selected, updated)
                                appearance = updated
                            }
                        }
                        status?.let {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(it, color = exhibitMuted, fontSize = 12.sp)
                                if (previewError != null && !importing && !pickerOpen) {
                                    ExhibitButton("重试") { previewAttempt++ }
                                }
                            }
                        }
                    }
                }
            },
        )
    }
}

