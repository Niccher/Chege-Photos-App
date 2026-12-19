package com.niccher.chege_photos_app.utils

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.math.min

/**
 * Streams a bounded byte range [offset, offset + length) from a local File or Android Content URI
 * using a 64 KB buffer so chunked uploads never load large media into JVM heap memory.
 */
class ChunkSliceRequestBody(
    private val file: File?,
    private val contentResolver: ContentResolver?,
    private val uri: Uri?,
    private val offset: Long,
    private val length: Long,
    private val mediaType: MediaType = "application/octet-stream".toMediaType(),
    private val context: Context? = null
) : RequestBody() {

    init {
        require(offset >= 0L) { "offset must be >= 0" }
        require(length > 0L) { "length must be > 0" }
        require(file != null || (contentResolver != null && uri != null)) {
            "Either file or (contentResolver + uri) must be provided"
        }
    }

    override fun contentType(): MediaType = mediaType

    override fun contentLength(): Long = length

    override fun isOneShot(): Boolean = true

    override fun writeTo(sink: BufferedSink) {
        val buffer = ByteArray(64 * 1024)

        if (file != null && file.exists()) {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(offset)
                var remaining = length
                while (remaining > 0L) {
                    val toRead = min(buffer.size.toLong(), remaining).toInt()
                    val read = raf.read(buffer, 0, toRead)
                    if (read == -1) break
                    sink.write(buffer, 0, read)
                    remaining -= read
                }
            }
            return
        }

        val resolver = contentResolver ?: throw IOException("ContentResolver unavailable")
        val targetUri = uri ?: throw IOException("URI unavailable")

        // Prefer seekable ParcelFileDescriptor channel with setRequireOriginal; fall back to InputStream skip loop
        val pfd = try {
            if (context != null) {
                MediaLocationUtils.openOriginalFileDescriptor(context, targetUri, "r")
            } else {
                resolver.openFileDescriptor(targetUri, "r")
            }
        } catch (_: Exception) {
            null
        }

        if (pfd != null) {
            pfd.use { descriptor ->
                FileInputStream(descriptor.fileDescriptor).use { fis ->
                    try {
                        fis.channel.position(offset)
                    } catch (_: Exception) {
                        skipFully(fis, offset)
                    }
                    copyBounded(fis, sink, buffer, length)
                }
            }
            return
        }

        val input = (if (context != null) {
            MediaLocationUtils.openOriginalInputStream(context, targetUri)
        } else {
            resolver.openInputStream(targetUri)
        }) ?: throw IOException("Could not open input stream for URI: $targetUri")
        input.use { stream ->
            skipFully(stream, offset)
            copyBounded(stream, sink, buffer, length)
        }
    }

    private fun skipFully(stream: java.io.InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val discard = ByteArray(16 * 1024)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val read = stream.read(discard, 0, min(discard.size.toLong(), remaining).toInt())
                if (read == -1) {
                    throw IOException("Unexpected EOF while seeking to offset $bytesToSkip")
                }
                remaining -= read
            }
        }
    }

    private fun copyBounded(
        stream: java.io.InputStream,
        sink: BufferedSink,
        buffer: ByteArray,
        bytesToCopy: Long
    ) {
        var remaining = bytesToCopy
        while (remaining > 0L) {
            val toRead = min(buffer.size.toLong(), remaining).toInt()
            val read = stream.read(buffer, 0, toRead)
            if (read == -1) break
            sink.write(buffer, 0, read)
            remaining -= read
        }
    }
}
