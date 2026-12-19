package com.niccher.chege_photos_app

import com.niccher.chege_photos_app.utils.ChunkSliceRequestBody
import com.niccher.chege_photos_app.utils.ProgressRequestBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChunkSliceRequestBodyTest {

    @Test
    fun streamsExactByteRangeAndIsOneShot() {
        val tempFile = File.createTempFile("chunk_slice_test_", ".bin")
        try {
            val payload = ByteArray(100_000) { idx -> (idx % 251).toByte() }
            tempFile.writeBytes(payload)

            val offset = 32_768L
            val length = 40_000L
            val sliceBody = ChunkSliceRequestBody(
                file = tempFile,
                contentResolver = null,
                uri = null,
                offset = offset,
                length = length
            )

            assertTrue("ChunkSliceRequestBody must be one-shot to prevent OkHttp RAM buffering", sliceBody.isOneShot())
            assertEquals(length, sliceBody.contentLength())

            val buffer = Buffer()
            sliceBody.writeTo(buffer)
            val actual = buffer.readByteArray()

            val expected = payload.copyOfRange(offset.toInt(), (offset + length).toInt())
            assertArrayEquals(expected, actual)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun progressRequestBodyPreservesOneShotAndReportsProgress() {
        val tempFile = File.createTempFile("chunk_progress_test_", ".bin")
        try {
            val payload = ByteArray(16_384) { 0x2A }
            tempFile.writeBytes(payload)

            val sliceBody = ChunkSliceRequestBody(
                file = tempFile,
                contentResolver = null,
                uri = null,
                offset = 0L,
                length = payload.size.toLong()
            )
            var lastProgress = 0f
            val monitored = ProgressRequestBody(sliceBody) { p -> lastProgress = p }

            assertTrue("ProgressRequestBody must be one-shot", monitored.isOneShot())

            val sink = Buffer()
            monitored.writeTo(sink)
            assertEquals(payload.size.toLong(), sink.size)
            assertEquals(1f, lastProgress, 0.01f)
        } finally {
            tempFile.delete()
        }
    }
}
