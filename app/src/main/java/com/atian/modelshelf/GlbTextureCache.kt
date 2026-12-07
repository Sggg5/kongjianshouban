package com.atian.modelshelf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject

private const val PREVIEW_TEXTURE_LIMIT = 2048
private const val MAX_METADATA_BYTES = 4 * 1024 * 1024

/**
 * Rewrites large embedded JPEGs for local rendering. Buffer views keep their
 * indices and offsets so the original geometry can be copied as-is.
 */
internal fun writeTextureCache(source: File, destination: File): Boolean =
    RandomAccessFile(source, "r").use { file ->
        val header = ByteArray(20).also(file::readFully)
        val fields = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        if (fields.int != 0x46546C67 || fields.int != 2 || fields.int.toLong() != file.length()) return false
        val jsonLength = fields.int
        if (jsonLength !in 4..MAX_METADATA_BYTES || fields.int != 0x4E4F534A) return false
        val metadata = ByteArray(jsonLength).also(file::readFully)
        val document = JSONObject(String(metadata, Charsets.UTF_8))
        if ((document.optJSONArray("extensionsUsed")?.length() ?: 0) != 0) return false
        val images = document.optJSONArray("images") ?: return false
        val views = document.optJSONArray("bufferViews") ?: return false
        val binHeader = ByteArray(8).also(file::readFully)
        val bin = ByteBuffer.wrap(binHeader).order(ByteOrder.LITTLE_ENDIAN)
        val binLength = bin.int
        val binStart = file.filePointer
        if (binLength < 0 || bin.int != 0x004E4942 || binStart + binLength != file.length()) return false

        val replacements = mutableMapOf<Int, ByteArray>()
        for (index in 0 until images.length()) {
            val image = images.getJSONObject(index)
            if (image.optString("mimeType") != "image/jpeg") continue
            val viewIndex = image.optInt("bufferView", -1)
            if (viewIndex in replacements) continue
            val view = views.optJSONObject(viewIndex) ?: continue
            if (view.optInt("buffer", -1) != 0 || view.has("target") || view.has("byteStride")) continue
            val offset = view.optInt("byteOffset", 0)
            val length = view.optInt("byteLength", 0)
            if (offset < 0 || length <= 0 || offset.toLong() + length > binLength) continue
            // Keep any views that share storage intact.
            if ((0 until views.length()).any { otherIndex ->
                    if (otherIndex == viewIndex) return@any false
                    val other = views.getJSONObject(otherIndex)
                    val otherOffset = other.optInt("byteOffset", 0).toLong()
                    otherOffset < offset.toLong() + length &&
                        offset < otherOffset + other.optInt("byteLength", 0)
                }
            ) continue
            val accessors = document.optJSONArray("accessors")
            if (accessors != null && (0 until accessors.length()).any { accessorIndex ->
                    val accessor = accessors.getJSONObject(accessorIndex)
                    val sparse = accessor.optJSONObject("sparse")
                    accessor.optInt("bufferView", -1) == viewIndex ||
                        sparse?.optJSONObject("indices")?.optInt("bufferView", -1) == viewIndex ||
                        sparse?.optJSONObject("values")?.optInt("bufferView", -1) == viewIndex
                }
            ) continue
            file.seek(binStart + offset)
            val compressed = ByteArray(length).also(file::readFully)
            val resized = downsampleJpeg(compressed) ?: continue
            if (resized.size < length) {
                view.put("byteLength", resized.size)
                replacements[viewIndex] = resized
            }
        }
        if (replacements.isEmpty()) return false

        val json = document.toString().toByteArray(Charsets.UTF_8)
        val padding = (4 - json.size % 4) % 4
        val newBinStart = header.size + json.size + padding + binHeader.size
        fields.putInt(8, newBinStart + binLength)
        fields.putInt(12, json.size + padding)
        destination.outputStream().buffered().use { output ->
            output.write(header)
            output.write(json)
            repeat(padding) { output.write(0x20) }
            output.write(binHeader)
            source.inputStream().buffered().use { input ->
                input.skipNBytes(binStart)
                input.copyTo(output)
            }
        }
        RandomAccessFile(destination, "rw").use { output ->
            for ((viewIndex, jpeg) in replacements) {
                output.seek(newBinStart.toLong() + views.getJSONObject(viewIndex).optInt("byteOffset", 0))
                output.write(jpeg)
            }
        }
        true
    }

private fun downsampleJpeg(compressed: ByteArray): ByteArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(compressed, 0, compressed.size, bounds)
    val longest = maxOf(bounds.outWidth, bounds.outHeight)
    if (bounds.outMimeType != "image/jpeg" || longest <= PREVIEW_TEXTURE_LIMIT) return null

    var sample = 2
    while ((longest.toLong() + sample - 1) / sample > PREVIEW_TEXTURE_LIMIT) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val image = BitmapFactory.decodeByteArray(compressed, 0, compressed.size, options) ?: return null
    return try {
        val output = ByteArrayOutputStream()
        if (image.compress(Bitmap.CompressFormat.JPEG, 94, output)) output.toByteArray() else null
    } finally {
        image.recycle()
    }
}
