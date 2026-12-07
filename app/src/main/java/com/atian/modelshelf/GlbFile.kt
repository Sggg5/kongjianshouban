package com.atian.modelshelf

import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal const val MAX_GLB_BYTES = 100 * 1024 * 1024

internal class ModelImportException(message: String) : Exception(message)

internal fun copyGlb(input: InputStream, output: OutputStream) {
    val header = input.readNBytes(20)
    if (header.size != 20) throw ModelImportException("GLB 文件不完整")
    val fields = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
    if (fields.int != 0x46546C67 || fields.int != 2) {
        throw ModelImportException("请选择 GLB 2.0 格式的模型")
    }
    val declaredSize = fields.int.toLong() and 0xffffffffL
    val jsonSize = fields.int.toLong() and 0xffffffffL
    val jsonType = fields.int
    if (declaredSize > MAX_GLB_BYTES) throw ModelImportException("模型超过 100 MB")
    if (jsonSize < 4 || jsonSize % 4 != 0L || 20 + jsonSize > declaredSize || jsonType != 0x4E4F534A) {
        throw ModelImportException("GLB 文件结构无效")
    }

    output.write(header)
    val buffer = ByteArray(64 * 1024)
    var remaining = declaredSize - header.size
    while (remaining > 0) {
        val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
        if (count < 0) throw ModelImportException("GLB 文件不完整")
        output.write(buffer, 0, count)
        remaining -= count
    }
    if (input.read() != -1) throw ModelImportException("GLB 文件长度无效")
}
