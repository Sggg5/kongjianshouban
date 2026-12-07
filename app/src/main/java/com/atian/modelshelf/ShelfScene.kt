package com.atian.modelshelf

import android.util.Log
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.animation.AnimationBindTarget
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.ecs.animation.EaseType
import com.pico.spatial.core.ecs.animation.RepeatMode
import com.pico.spatial.core.ecs.animation.TweenAnimation
import com.pico.spatial.core.ecs.resource.AnimationResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sqrt

internal const val FLOAT_RISE_METERS = 0.022f
private const val AUTOMATIC_SPIN_SECONDS = 18f

internal class ShelfScene(content: SpatialViewContent) {
    private val root = Entity()
    private val hitMaterial = PhysicsMaterialResource()
    private var shown: Spot? = null
    private var fitting: Spot? = null
    private var modelExtent by mutableStateOf<Vector3?>(null)
    private var motionVisible = false

    init {
        root.addChild(light(-0.55f, -0.32f, 1050f))
        content.addEntity(root)
    }

    suspend fun show(
        model: ShelfModel,
        library: ModelLibrary,
        appearance: FigureAppearance,
        waitForVisualBounds: Boolean = false,
    ) {
        shown?.close()
        shown = null
        modelExtent = null
        val entity = library.load(model)
        val spot = Spot(model.id)
        fitting = spot
        try {
            spot.fit(entity, waitForVisualBounds)
            spot.reveal()
            spot.update(appearance, motionVisible)
            shown = spot
            modelExtent = spot.extent
        } finally {
            if (fitting === spot) {
                fitting = null
                if (shown !== spot) spot.close()
            }
        }
    }

    fun updateAppearance(appearance: FigureAppearance, sighted: Boolean) {
        motionVisible = sighted
        shown?.update(appearance, sighted)
    }

    fun originalExtent(appearance: FigureAppearance): Vector3? {
        val percent = appearance.originalPercent ?: return null
        val extent = modelExtent ?: return null
        val factor = percent / 100f
        val diameter = hypot(extent.x, extent.z) * factor
        return Vector3(diameter, extent.y * factor, diameter)
    }

    fun turn(appearance: FigureAppearance, deltaDegrees: Float): FigureAppearance {
        val base = if (appearance.motion == FigureMotion.Rotate) {
            appearance.copy(
                yawDegrees = shown?.displayedYaw() ?: appearance.yawDegrees,
                motion = FigureMotion.Still,
            )
        } else {
            appearance
        }
        return base.turnedBy(deltaDegrees)
    }

    private inner class Spot(private val id: String) {
        private var hitShape: ShapeResource? = null
        var extent = Vector3.ZERO
            private set
        private var fitScale = 1f
        private val stand = TransformComponent()
        private val pivot = Entity().apply { components.set(stand) }
        private var motion = FigureMotion.Still
        private var yawDegrees = 0f
        private var animation: AnimationResource? = null
        private var playback: AnimationPlaybackController? = null
        private val holder = Entity().apply {
            components.set(TransformComponent().apply {
                setPosition(Vector3(0f, 0.04f, 0f))
            })
            enabled = false
        }

        init {
            holder.addChild(pivot)
            root.addChild(holder)
        }

        suspend fun fit(model: Entity, waitForVisualBounds: Boolean) {
            val fit = TransformComponent()
            val group = Entity().apply { components.set(fit) }
            pivot.addChild(group)
            group.addChild(model)
            var bounds = model.getVisualBounds(group)
            if (waitForVisualBounds && bounds.size == Vector3.ZERO) {
                withFrameNanos { }
                bounds = model.getVisualBounds(group)
            }
            val extent = bounds.size
            val diameter = sqrt(extent.x.toDouble() * extent.x + extent.z.toDouble() * extent.z)
            val largest = maxOf(extent.y.toDouble(), diameter)
            require(largest.isFinite() && largest > 0f && bounds.center.y.isFinite() &&
                bounds.center.x.isFinite() && bounds.center.z.isFinite()) { "Invalid model bounds: $bounds" }
            val scale = (0.26 / largest).toFloat()
            require(scale.isFinite() && scale > 0f)
            this.extent = extent
            fitScale = scale
            fit.setScaleVector(Vector3(scale, scale, scale))
            fit.setPosition(Vector3(-bounds.center.x * scale, -bounds.center.y * scale, -bounds.center.z * scale))
            addHitTarget(Vector3(extent.x * scale, extent.y * scale, extent.z * scale))
        }

        private fun addHitTarget(size: Vector3) {
            val shape = ShapeResource.createBox(Vector3(
                size.x.coerceAtLeast(0.035f), size.y.coerceAtLeast(0.035f), size.z.coerceAtLeast(0.035f),
            ))
            hitShape = shape
            pivot.addChild(Entity().apply {
                setName(MODEL_HIT_PREFIX + this@Spot.id)
                components.set(TransformComponent())
                components.set(InteractableComponent())
                components.set(CollisionComponent(collisionShape = listOf(shape), physicsMaterial = hitMaterial))
            })
        }

        fun reveal() { holder.enabled = true }

        fun displayedYaw(): Float = figureYawDegrees(stand.quaternion)

        fun close() {
            stopMotion()
            holder.destroy()
            hitShape?.close()
            hitShape = null
        }

        fun update(appearance: FigureAppearance, sighted: Boolean) {
            val scale = appearance.renderScale(fitScale)
            stand.setScaleVector(Vector3(scale, scale, scale))
            val changedMotion = motion != appearance.motion
            if (changedMotion) {
                stopMotion()
                motion = appearance.motion
                stand.setPosition(Vector3.ZERO)
            }
            if (changedMotion || yawDegrees != appearance.yawDegrees) {
                if (!changedMotion && motion == FigureMotion.Rotate) stopMotion()
                yawDegrees = appearance.yawDegrees
                stand.setQuaternion(Quat(Vector3(0f, 1f, 0f), (yawDegrees * PI / 180).toFloat()))
            }
            if (motion == FigureMotion.Still) return

            try {
                val current = playback
                if (current != null && current.valid) {
                    if (sighted && current.isPaused()) current.resume()
                    if (!sighted && current.isPlaying()) current.pause()
                } else if (sighted) {
                    stopMotion()
                    startMotion()
                }
            } catch (error: Exception) {
                Log.w("ModelShelf", "Could not play figure motion", error)
                stopMotion()
            }
        }

        private fun startMotion() {
            val tween = when (motion) {
                FigureMotion.Still -> return
                FigureMotion.Rotate -> {
                    TweenAnimation.createTweenAnimation(
                        bindTarget = AnimationBindTarget.bindEulerAngles(),
                        from = EulerAngles(0f, yawDegrees, 0f),
                        to = EulerAngles(0f, yawDegrees + 360f, 0f),
                        duration = AUTOMATIC_SPIN_SECONDS, repeatMode = RepeatMode.RESTART, repeatCount = -1,
                        easeType = EaseType.LINEAR,
                    )
                }
                FigureMotion.FloatUp -> TweenAnimation.createTweenAnimation(
                    bindTarget = AnimationBindTarget.bindPosition(),
                    from = Vector3.ZERO, to = Vector3(0f, FLOAT_RISE_METERS, 0f),
                    duration = 2.2f, repeatMode = RepeatMode.REVERSE, repeatCount = -1,
                    easeType = EaseType.EASE_INOUT_CUBIC,
                )
            }
            val resource = AnimationResource.generateWithTweenAnimation(tween)
            animation = resource
            playback = pivot.playAnimation(resource)
        }

        private fun stopMotion() {
            playback?.use { if (it.valid) it.stop() }
            playback = null
            animation?.close()
            animation = null
        }
    }

    fun close() {
        fitting?.close()
        fitting = null
        shown?.close()
        root.destroy()
        hitMaterial.close()
    }

    private fun light(pitch: Float, yaw: Float, intensity: Float) = Entity().apply {
        components.set(DirectionalLightComponent(Color4(1f, 1f, 1f, 1f), intensity, false))
        components.set(TransformComponent().apply {
            setQuaternion(Quat(Vector3(0f, 1f, 0f), yaw) * Quat(Vector3(1f, 0f, 0f), pitch))
        })
    }

}

