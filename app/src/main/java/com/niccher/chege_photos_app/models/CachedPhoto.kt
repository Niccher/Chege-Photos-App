package com.niccher.chege_photos_app.models

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Entity(tableName = "cached_photos")
@Serializable
data class CachedPhoto(
    @PrimaryKey val id: String,
    val filename: String,
    val path: String,
    val thumbnail_path: String?,
    val size: String?,
    val taken_at: String?,
    val width: Int?,
    val height: Int?,
    val latitude: String?,
    val longitude: String?,
    val exif_data: String?,
    val mime_type: String?,
    val is_favorite: Int = 0,
    val album_id: Int? = null,
    val created_at: String? = null,
    val updated_at: String? = null,
    val sha256: String? = null,
    val ocr_text: String? = null,
    val ai_caption: String? = null,
    val audio_transcript: String? = null,
    val transcript_segments: String? = null
) {
    fun toPhoto() = Photo(
        id = id,
        filename = filename,
        path = path,
        thumbnail_path = thumbnail_path,
        size = size,
        taken_at = taken_at,
        width = width?.toString(),
        height = height?.toString(),
        latitude = latitude,
        longitude = longitude,
        exif_data = exif_data,
        mime_type = mime_type,
        is_favorite = is_favorite.toString(),
        album_id = album_id?.toString(),
        created_at = created_at,
        updated_at = updated_at,
        file_hash = sha256,
        ocr_text = ocr_text,
        ai_caption = ai_caption,
        audio_transcript = audio_transcript,
        transcript_segments = transcript_segments
    )
}

fun Photo.toCachedPhoto() = CachedPhoto(
    id = id ?: "",
    filename = filename,
    path = path,
    thumbnail_path = thumbnail_path,
    size = size,
    taken_at = taken_at,
    width = width?.toIntOrNull(),
    height = height?.toIntOrNull(),
    latitude = latitude,
    longitude = longitude,
    exif_data = exif_data,
    mime_type = mime_type,
    is_favorite = is_favorite?.toIntOrNull() ?: 0,
    album_id = album_id?.toIntOrNull(),
    created_at = created_at,
    updated_at = updated_at,
    sha256 = file_hash,
    ocr_text = ocr_text,
    ai_caption = ai_caption,
    audio_transcript = audio_transcript,
    transcript_segments = transcript_segments
)
