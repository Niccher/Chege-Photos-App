package com.niccher.chege_photos_app.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class UploadResponse(
    val status: String? = null,
    val message: JsonElement? = null,
    val id: Int? = null,
    val is_duplicate: Boolean? = false
) {
    val messageText: String?
        get() = try {
            message?.jsonPrimitive?.content ?: message?.toString()
        } catch (e: Exception) {
            message?.toString()
        }
}

@Serializable
data class ChunkedInitResponse(
    val status: String? = null,
    val message: String? = null,
    val upload_id: String? = null,
    val chunk_size: Long = 8_388_608L,
    val total_parts: Int = 1,
    val expires_in: Int = 86400,
    val is_duplicate: Boolean = false,
    val id: Int? = null
)

@Serializable
data class ChunkedPartResponse(
    val status: String? = null,
    val message: String? = null,
    val part_number: Int? = null,
    val etag: String? = null,
    val bytes: Long? = null,
    val uploaded_parts: List<Int> = emptyList()
)

@Serializable
data class ChunkedStatusResponse(
    val status: String? = null,
    val upload_id: String? = null,
    val chunk_size: Long = 8_388_608L,
    val total_parts: Int = 1,
    val uploaded_parts: List<Int> = emptyList()
)
