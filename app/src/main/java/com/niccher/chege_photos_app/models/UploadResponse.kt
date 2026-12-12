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
