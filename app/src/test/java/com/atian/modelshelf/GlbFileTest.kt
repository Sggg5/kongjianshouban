package com.atian.modelshelf

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class GlbFileTest {
    @Test
    fun copiesACompleteModelByteForByte() {
        val model = sampleGlb()
        val output = ByteArrayOutputStream()
        copyGlb(ByteArrayInputStream(model), output)
        assertArrayEquals(model, output.toByteArray())
    }

    @Test
    fun rejectsTruncatedAndTrailingData() {
        val model = sampleGlb()
        for (invalid in listOf(model.copyOf(11), model.copyOf(model.size - 1), model + 0.toByte())) {
            assertThrows(ModelImportException::class.java) {
                copyGlb(ByteArrayInputStream(invalid), ByteArrayOutputStream())
            }
        }
    }

    @Test
    fun rejectsUnsupportedVersionAndOversizedHeader() {
        for (invalid in listOf(sampleGlb(version = 1), sampleGlb(size = MAX_GLB_BYTES + 1))) {
            assertThrows(ModelImportException::class.java) {
                copyGlb(ByteArrayInputStream(invalid), ByteArrayOutputStream())
            }
        }
    }

    private fun sampleGlb(version: Int = 2, size: Int? = null): ByteArray {
        val json = """{"asset":{"version":"2.0"}} """.toByteArray()
        return ByteBuffer.allocate(20 + json.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x46546C67).putInt(version).putInt(size ?: 20 + json.size)
            .putInt(json.size).putInt(0x4E4F534A).put(json).array()
    }
}
