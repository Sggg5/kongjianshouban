package com.atian.modelshelf

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal data class ShelfModel(val id: String, val name: String)

internal val builtInFigure = ShelfModel("builtin-chunhua", "春华")
private const val BUILT_IN_ASSET = "models/chunhua.glb"

internal const val MIN_FIGURE_SCALE_STEP = -5
internal const val MAX_FIGURE_SCALE_STEP = 3

internal enum class FigureMotion(val label: String) {
    Still("静止"), Rotate("旋转"), FloatUp("浮动");

    companion object {
        fun fromSaved(value: String?): FigureMotion = entries.firstOrNull { it.name == value } ?: Still
    }
}

internal data class FigureAppearance(
    val scaleStep: Int,
    val yawDegrees: Float = 0f,
    val originalPercent: Int? = null,
    val motion: FigureMotion = FigureMotion.Still,
) {
    val sizePercent: Int get() = originalPercent ?: (100 + scaleStep * 10)

    fun renderScale(fitScale: Float): Float =
        sizePercent / 100f / (if (originalPercent == null) 1f else fitScale)

    fun turnedBy(deltaDegrees: Float): FigureAppearance =
        copy(yawDegrees = (yawDegrees + deltaDegrees).mod(360f))

    fun stepSize(delta: Int): FigureAppearance = if (originalPercent != null) {
        copy(originalPercent = (originalPercent + 10 * delta).coerceIn(10, 100))
    } else {
        copy(scaleStep = (scaleStep + delta).coerceIn(MIN_FIGURE_SCALE_STEP, MAX_FIGURE_SCALE_STEP))
    }
}

private val modelWrites = Mutex()
private val textureCacheWrites = Mutex()
private val modelLoads = Mutex()

internal class ModelLibrary(context: Context) {
    private val resolver = context.contentResolver
    private val assets = context.assets
    private val prefs = context.getSharedPreferences("shelf", Context.MODE_PRIVATE)
    private val directory = File(context.filesDir, "models")
    private val textureCache = File(context.cacheDir, "glb-textures-v1")

    private fun index() = JSONArray(prefs.getString("models", "[]"))

    fun models(): List<ShelfModel> {
        val index = index()
        return buildList {
            add(builtInFigure)
            for (i in 0 until index.length()) {
                val item = index.getJSONObject(i)
                if (item.optBoolean("picture")) continue
                val model = ShelfModel(item.getString("id"), item.getString("name"))
                if (file(model).isFile) add(model)
            }
        }
    }

    fun selection(): String = prefs.getString("selection", null) ?: builtInFigure.id

    fun hasSeenQuickGuide() = prefs.getBoolean("quickGuideSeen", false)

    fun finishQuickGuide() {
        prefs.edit().putBoolean("quickGuideSeen", true).apply()
    }

    fun select(model: ShelfModel) {
        prefs.edit().putString("selection", model.id).apply()
    }

    fun appearance(model: ShelfModel): FigureAppearance {
        val key = model.id
        return FigureAppearance(
            prefs.getInt("$key.scale", 0).coerceIn(MIN_FIGURE_SCALE_STEP, MAX_FIGURE_SCALE_STEP),
            yawDegrees = prefs.getFloat("$key.yaw", prefs.getInt("$key.angle", 0) * 30f),
            motion = FigureMotion.fromSaved(prefs.getString("$key.motion", null)),
        )
    }

    fun saveAppearance(model: ShelfModel, appearance: FigureAppearance) {
        val key = model.id
        prefs.edit().putInt("$key.scale", appearance.scaleStep)
            .putFloat("$key.yaw", appearance.yawDegrees)
            .putString("$key.motion", appearance.motion.name)
            .apply()
    }

    private fun file(model: ShelfModel) = File(directory, "${model.id}.glb")

    suspend fun load(model: ShelfModel): Entity {
        if (model.id == builtInFigure.id) {
            return modelLoads.withLock {
                assets.openFd(BUILT_IN_ASSET).use { Entity.loadSuspend(it, ModelFormat.GLTF) }
            }
        }
        val source = file(model)
        val renderFile = withContext(Dispatchers.IO) {
            textureCacheWrites.withLock { textureCacheFor(source) }
        }
        return modelLoads.withLock {
            try {
                loadFile(renderFile)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (renderFile == source) throw error
                Log.w("ModelShelf", "Cached GLB could not load, retrying original", error)
                loadFile(source)
            }
        }
    }

    private fun textureCacheFor(source: File): File {
        val cached = File(textureCache, source.name)
        if (cached.isFile) return cached
        return try {
            check(textureCache.isDirectory || textureCache.mkdirs())
            val staging = File.createTempFile("texture-", ".part", textureCache)
            try {
                if (writeTextureCache(source, staging) && staging.renameTo(cached)) cached else source
            } finally {
                staging.delete()
            }
        } catch (error: Exception) {
            Log.w("ModelShelf", "Could not prepare lighter GLB textures", error)
            source
        }
    }

    private suspend fun loadFile(source: File): Entity {
        val descriptor = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(descriptor, 0, source.length()).use { asset ->
            Entity.loadSuspend(asset, ModelFormat.GLTF)
        }
    }

    suspend fun import(uri: Uri): ShelfModel = withContext(Dispatchers.IO) {
        modelWrites.withLock { importDocument(uri) }
    }

    suspend fun importDocuments(uris: List<Uri>): FileImportResult = withContext(Dispatchers.IO) {
        modelWrites.withLock {
            val added = mutableListOf<ShelfModel>()
            var firstError: String? = null
            for (uri in uris) {
                try {
                    added.add(importDocument(uri))
                } catch (error: Exception) {
                    Log.w("ModelShelf", "System file import failed", error)
                    if (firstError == null) {
                        firstError = (error as? ModelImportException)?.message ?: "无法读取选中的文件"
                    }
                }
            }
            val message = when {
                added.isEmpty() -> firstError
                added.size < uris.size -> "已导入 ${added.size} 件，${uris.size - added.size} 件失败"
                else -> null
            }
            FileImportResult(added, message)
        }
    }

    private fun importDocument(uri: Uri): ShelfModel {
        if (resolver.getType(uri)?.startsWith("image/") == true) throw ModelImportException("请选择 GLB 手办")
        val displayName = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        val name = displayName?.let { if (it.endsWith(".glb", ignoreCase = true)) it.dropLast(4) else it }
            ?.trim()?.take(80)?.ifEmpty { null } ?: "导入手办"
        check(directory.isDirectory || directory.mkdirs())
        val model = ShelfModel(UUID.randomUUID().toString(), name)
        val temporary = File(directory, "${model.id}.part")
        val destination = file(model)
        try {
            val input = resolver.openInputStream(uri) ?: throw ModelImportException("无法打开所选文件")
            input.buffered().use { source ->
                temporary.outputStream().buffered().use { output -> copyGlb(source, output) }
            }
            check(temporary.renameTo(destination))
            try {
                val updated = index().put(JSONObject().put("id", model.id).put("name", model.name))
                check(prefs.edit().putString("models", updated.toString()).commit())
            } catch (error: Exception) {
                destination.delete()
                throw error
            }
            return model
        } finally {
            temporary.delete()
        }
    }
}

