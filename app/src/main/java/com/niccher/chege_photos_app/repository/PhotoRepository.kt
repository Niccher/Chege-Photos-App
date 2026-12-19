package com.niccher.chege_photos_app.repository

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import com.niccher.chege_photos_app.data.AppDatabase
import com.niccher.chege_photos_app.models.toCachedPhoto
import com.niccher.chege_photos_app.models.Photo
import com.niccher.chege_photos_app.network.ApiClient
import com.niccher.chege_photos_app.models.PhotoListResponse
import com.niccher.chege_photos_app.utils.DeviceFingerprint
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Response
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

sealed class PhotoSyncResult {
    data object Success : PhotoSyncResult()
    data class Error(val message: String) : PhotoSyncResult()
}

data class LocalPhoto(
    val uri: Uri,
    val file: File?,
    val name: String,
    val size: Long,
    val folderName: String = "Other",
    val isUploaded: Boolean = false,
    val sha256: String? = null
)

class PhotoRepository(private val context: Context) {
    private val database = AppDatabase.getDatabase(context)
    private val photoDao = database.photoDao()
    private val localSyncDao = database.localSyncDao()
    private val offlineActionDao = database.offlineActionDao()

    companion object {
        private val json = kotlinx.serialization.json.Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        @Volatile
        private var lastServerCheckSuccessTime: Long = 0L
        @Volatile
        private var lastServerCheckFailureTime: Long = 0L
        private const val REACHABILITY_RECHECK_WINDOW_MS = 15_000L // 15 seconds cooldown
    }

    suspend fun isServerReachable(): Boolean = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (now - lastServerCheckSuccessTime < 60_000L) {
            return@withContext true
        }

        try {
            val response = ApiClient.getPhotoService(context).ping()
            lastServerCheckSuccessTime = System.currentTimeMillis()
            true
        } catch (_: Exception) {
            false
        }
    }

    val photosRefreshTrigger = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    fun observeUploadedUris(): Flow<Set<String>> {
        return localSyncDao.observeUploadedUris().map { it.toHashSet() }
    }

    fun observeUploadedRecords(): Flow<List<com.niccher.chege_photos_app.data.LocalSyncRecord>> {
        return localSyncDao.observeUploadedRecords()
    }

    suspend fun getLocalPhotos(): List<LocalPhoto> = withContext(Dispatchers.IO) {
        val photos = mutableListOf<LocalPhoto>()
        val cachedSha256Set = try {
            photoDao.getAllCachedSha256().filter { it.isNotBlank() }.toHashSet()
        } catch (_: Exception) {
            emptySet<String>()
        }
        val syncRecordsMap = try {
            localSyncDao.getAllRecords().associateBy { it.mediaUri }
        } catch (_: Exception) {
            emptyMap<String, com.niccher.chege_photos_app.data.LocalSyncRecord>()
        }

        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                MediaStore.MediaColumns.BUCKET_DISPLAY_NAME
            } else {
                MediaStore.MediaColumns.DATA // Fallback to parse folder name from path
            }
        )

        val contentUris = listOf(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        )

        for (baseUri in contentUris) {
            val cursor = context.contentResolver.query(
                baseUri,
                projection,
                null,
                null,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC"
            )

            cursor?.use {
                val idCol = it.getColumnIndex(MediaStore.MediaColumns._ID)
                val dataCol = it.getColumnIndex(MediaStore.MediaColumns.DATA)
                val nameCol = it.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeCol = it.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val bucketCol = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    it.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                } else {
                    it.getColumnIndex(MediaStore.MediaColumns.DATA)
                }
                while (it.moveToNext()) {
                    val id = if (idCol >= 0) it.getLong(idCol) else -1L
                    val path = if (dataCol >= 0) it.getString(dataCol) else null
                    val displayName = if (nameCol >= 0) it.getString(nameCol) else "media_$id"
                    val fileSize = if (sizeCol >= 0) it.getLong(sizeCol) else 0L
                    
                    var folder = "Other"
                    if (bucketCol >= 0) {
                        val rawFolder = it.getString(bucketCol)
                        if (!rawFolder.isNullOrBlank()) {
                            folder = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                                rawFolder
                            } else {
                                // Extract parent directory name from path
                                val file = File(rawFolder)
                                file.parentFile?.name ?: "Other"
                            }
                        }
                    }
                    if ((folder == "Other" || folder.isBlank()) && path != null) {
                        val parentName = File(path).parentFile?.name
                        if (!parentName.isNullOrBlank()) {
                            folder = parentName
                        }
                    }

                    val uri = ContentUris.withAppendedId(baseUri, id)
                    val file = if (path != null) File(path) else null
                    val uriStr = uri.toString()
                    val record = syncRecordsMap[uriStr]
                    val isUploaded = record?.isUploaded == true || (record?.sha256 != null && record.sha256 in cachedSha256Set)

                    if (file?.exists() == true || path != null) {
                        photos.add(LocalPhoto(
                            uri = uri,
                            file = file,
                            name = displayName,
                            size = fileSize,
                            folderName = folder,
                            isUploaded = isUploaded,
                            sha256 = record?.sha256
                        ))
                    }
                }
            }
        }

        photos
    }

    suspend fun clearLocalData() = withContext(Dispatchers.IO) {
        try {
            // 1. Cancel background workers
            try {
                androidx.work.WorkManager.getInstance(context).cancelAllWork()
            } catch (e: Exception) {
                Log.w("PhotoRepository", "Failed to cancel work manager jobs: ${e.message}")
            }

            // 2. Clear all Room tables
            try {
                database.clearAllTables()
            } catch (e: Exception) {
                Log.e("PhotoRepository", "Failed to clear room database tables", e)
            }

            // 3. Purge Coil disk & memory cache
            try {
                val imageLoader = ApiClient.getImageLoader(context)
                imageLoader.memoryCache?.clear()
                imageLoader.diskCache?.clear()
            } catch (e: Exception) {
                Log.w("PhotoRepository", "Failed to clear image caches: ${e.message}")
            }

            // 4. Clean local cache directory
            try {
                context.cacheDir.listFiles()?.forEach { file ->
                    file.deleteRecursively()
                }
            } catch (e: Exception) {
                Log.w("PhotoRepository", "Failed to clear cacheDir: ${e.message}")
            }

            Log.i("PhotoRepository", "Local user data, database, and image cache completely wiped.")
        } catch (e: Exception) {
            Log.e("PhotoRepository", "Error clearing local user data", e)
        }
    }

    suspend fun clearLocalUserData() = clearLocalData()

    fun getPhotosFlow(): Flow<List<Photo>> {
        return photoDao.getAllPhotos().map { list -> list.map { it.toPhoto() } }
    }

    suspend fun getRemotePhotos(sort: String? = null): List<Photo> {
        return try {
            val response = ApiClient.getPhotoService(context).getRemotePhotos(sort = sort)
            if (response.isSuccessful) {
                val remotePhotos = response.body()?.photos ?: emptyList()
                photoDao.clearAll()
                photoDao.insertPhotos(remotePhotos.map { it.toCachedPhoto() })
                remotePhotos
            } else {
                getCachedPhotos()
            }
        } catch (e: Exception) {
            getCachedPhotos()
        }
    }

    private suspend fun getCachedPhotos(): List<Photo> {
        return try {
            photoDao.getAllPhotosOnce().map { it.toPhoto() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun syncPhoto(photo: LocalPhoto, albumId: String? = null, onProgress: ((Float) -> Unit)? = null): PhotoSyncResult = withContext(Dispatchers.IO) {
        val tag = "UPLOAD"
        Log.v(tag, "=== START upload: ${photo.name} (${photo.size} bytes) ===")
        Log.v(tag, "File exists: ${photo.file?.exists()}, URI: ${photo.uri}")

        val mime = photo.name.substringAfterLast('.', "jpg").lowercase().let { ext ->
            when (ext) {
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "gif" -> "image/gif"
                "webp" -> "image/webp"
                "bmp" -> "image/bmp"
                "heic", "heif" -> "image/heic"
                "mp4" -> "video/mp4"
                "mov" -> "video/quicktime"
                "3gp" -> "video/3gpp"
                "avi" -> "video/x-msvideo"
                "mkv" -> "video/x-matroska"
                else -> "image/jpeg"
            }
        }
        Log.v(tag, "MIME: $mime")

        val sessionManager = com.niccher.chege_photos_app.utils.SessionManager(context)
        val maxMb = sessionManager.getMaxUploadSizeMb()
        val maxBytes = maxMb.toLong() * 1024L * 1024L
        if (photo.size > maxBytes) {
            Log.w(tag, "Photo ${photo.name} (${photo.size} bytes) exceeds max upload limit of ${maxMb}MB. Skipping.")
            return@withContext PhotoSyncResult.Error("Exceeds server limit of ${maxMb}MB")
        }

        val allowedExts = sessionManager.getAllowedExtensions()
        val fileExt = photo.name.substringAfterLast('.', "").lowercase()
        if (allowedExts.isNotEmpty() && fileExt.isNotBlank() && fileExt !in allowedExts) {
            Log.w(tag, "Photo ${photo.name} has extension .$fileExt not permitted by server. Skipping.")
            return@withContext PhotoSyncResult.Error("Extension .$fileExt not permitted")
        }

        if (!isServerReachable()) {
            Log.w(tag, "Backend server is unreachable. Skipping upload for ${photo.name}.")
            return@withContext PhotoSyncResult.Error("Server unreachable. Waiting for connection.")
        }

        try {
            val sha256 = com.niccher.chege_photos_app.utils.HashUtils.calculateSha256(context, photo.uri)
            if (sha256 != null) {
                // Check local database cache
                val cached = photoDao.getPhotoBySha256(sha256)
                if (cached != null) {
                    Log.i(tag, "Photo ${photo.name} matches local cached hash, skipping upload.")
                    localSyncDao.upsertUploaded(photo.uri.toString(), sha256, photo.size)
                    com.niccher.chege_photos_app.utils.UploadControlManager.recordUploadedItem(photo)
                    return@withContext PhotoSyncResult.Success
                }

                // Check server
                try {
                    val checkResponse = ApiClient.getPhotoService(context).checkPhotoExistsByHash(sha256)
                    if (checkResponse.isSuccessful && checkResponse.body()?.status == "success") {
                        Log.i(tag, "Photo ${photo.name} matches server hash, skipping upload.")
                        localSyncDao.upsertUploaded(photo.uri.toString(), sha256, photo.size)
                        com.niccher.chege_photos_app.utils.UploadControlManager.recordUploadedItem(photo)
                        return@withContext PhotoSyncResult.Success
                    }
                } catch (e: Exception) {
                    Log.w(tag, "Failed to check hash on server: ${e.message}")
                }
            }

            val deviceId = DeviceFingerprint.getDeviceId(context)
            val service = ApiClient.getPhotoService(context)
            val chunkThreshold = sessionManager.getChunkThresholdBytes()

            if (photo.size > chunkThreshold) {
                Log.d(tag, "Using resumable chunked upload for ${photo.name} (${photo.size} bytes > threshold $chunkThreshold)")
                return@withContext syncPhotoChunked(
                    photo = photo,
                    mime = mime,
                    sha256 = sha256,
                    deviceId = deviceId,
                    albumId = albumId,
                    preferredChunkSize = sessionManager.getChunkSizeBytes(),
                    service = service,
                    onProgress = onProgress
                )
            }

            // Prefer MediaStore Content URI with setRequireOriginal() so Android 10+ does not strip GPS EXIF
            val preferOriginalUri = com.niccher.chege_photos_app.utils.MediaLocationUtils.isMediaStoreUri(photo.uri)
            val body = if (!preferOriginalUri && photo.file?.exists() == true) {
                Log.v(tag, "Reading from file: ${photo.file.absolutePath}")
                val requestBody = photo.file.asRequestBody(mime.toMediaTypeOrNull())
                val monitoredBody = if (onProgress != null) {
                    com.niccher.chege_photos_app.utils.ProgressRequestBody(requestBody, onProgress)
                } else requestBody
                MultipartBody.Part.createFormData("file", photo.name, monitoredBody)
            } else {
                Log.v(tag, "Streaming original bytes from content URI: ${photo.uri}")
                val requestBody = com.niccher.chege_photos_app.utils.ContentUriRequestBody(
                    contentResolver = context.contentResolver,
                    uri = photo.uri,
                    contentType = mime.toMediaTypeOrNull(),
                    context = context
                )
                val monitoredBody = if (onProgress != null) {
                    com.niccher.chege_photos_app.utils.ProgressRequestBody(requestBody, onProgress)
                } else requestBody
                MultipartBody.Part.createFormData("file", photo.name, monitoredBody)
            }

            val deviceIdPart = MultipartBody.Part.createFormData("device_id", deviceId)
            val fingerprint = DeviceFingerprint.getFingerprint()
            val fingerprintPart = MultipartBody.Part.createFormData("device_fingerprint", fingerprint)
            Log.v(tag, "Device ID: $deviceId, Fingerprint: $fingerprint")

            val albumPart = albumId?.let { MultipartBody.Part.createFormData("album_id", it) }

            Log.d(tag, "Sending POST api/upload for ${photo.name}...")
            val response = service.uploadPhoto(body, deviceIdPart, fingerprintPart, albumPart)
            Log.d(tag, "Response HTTP ${response.code()}: ${response.message()}")

            val bodyStr = response.body()?.let { 
                json.encodeToString(kotlinx.serialization.serializer<com.niccher.chege_photos_app.models.UploadResponse>(), it)
            } ?: "null"
            Log.v(tag, "Response body: $bodyStr")

            if (!response.isSuccessful) {
                val errorBody = response.errorBody()?.string() ?: "HTTP ${response.code()}"
                Log.e(tag, "Upload FAILED: $errorBody")
                PhotoSyncResult.Error(errorBody)
            } else {
                val uploadResponse = response.body()
                val status = uploadResponse?.status ?: "unknown"
                Log.d(tag, "Upload result status: $status")
                if (status == "success") {
                    val msg = uploadResponse?.messageText ?: "OK"
                    Log.i(tag, "Upload SUCCESS: ${photo.name} — $msg")
                    
                    // Save uploaded metadata (including extracted EXIF/GPS) to local DB cache
                    if (sha256 != null) {
                        try {
                            val photoId = uploadResponse?.id?.toString() ?: java.util.UUID.randomUUID().toString()
                            val localMeta = if (mime.startsWith("image/")) {
                                com.niccher.chege_photos_app.utils.ExifMetadataExtractor.extractFromLocal(context, photo.uri, photo.file)
                            } else null
                            val cachedPhoto = com.niccher.chege_photos_app.models.CachedPhoto(
                                id = photoId,
                                filename = photo.name,
                                path = photo.file?.absolutePath ?: photo.uri.toString(),
                                thumbnail_path = null,
                                size = photo.size.toString(),
                                taken_at = localMeta?.capturedDateTime?.replaceFirst(':', '-')?.replaceFirst(':', '-')
                                    ?: java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date()),
                                width = localMeta?.width,
                                height = localMeta?.height,
                                latitude = localMeta?.latitude?.toString(),
                                longitude = localMeta?.longitude?.toString(),
                                exif_data = localMeta?.let { com.niccher.chege_photos_app.utils.ExifMetadataExtractor.toExifJson(it) },
                                mime_type = mime,
                                is_favorite = 0,
                                album_id = albumId?.toIntOrNull(),
                                created_at = null,
                                updated_at = null,
                                sha256 = sha256
                            )
                            photoDao.insertPhotos(listOf(cachedPhoto))
                        } catch (e: Exception) {
                            Log.w(tag, "Failed to cache uploaded photo locally: ${e.message}")
                        }
                    }

                    localSyncDao.upsertUploaded(photo.uri.toString(), sha256, photo.size)
                    com.niccher.chege_photos_app.utils.UploadControlManager.recordUploadedItem(photo)
                    photosRefreshTrigger.tryEmit(Unit)
                    PhotoSyncResult.Success
                } else {
                    val errMsg = uploadResponse?.messageText ?: "Unknown error"
                    Log.w(tag, "Upload returned error status: $errMsg")
                    PhotoSyncResult.Error(errMsg)
                }
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            lastServerCheckFailureTime = System.currentTimeMillis()
            Log.e(tag, "Upload EXCEPTION for ${photo.name}: ${e.localizedMessage}", e)
            PhotoSyncResult.Error(e.localizedMessage ?: "Unknown exception")
        }
    }

    private suspend fun syncPhotoChunked(
        photo: LocalPhoto,
        mime: String,
        sha256: String?,
        deviceId: String,
        albumId: String?,
        preferredChunkSize: Long,
        service: com.niccher.chege_photos_app.network.PhotoService,
        onProgress: ((Float) -> Unit)?
    ): PhotoSyncResult {
        val tag = "UPLOAD_CHUNKED"
        var uploadId: String? = null
        try {
            val initResp = service.initChunkedUpload(
                filename = photo.name,
                size = photo.size,
                mimeType = mime,
                sha256 = sha256,
                chunkSize = preferredChunkSize,
                deviceId = deviceId,
                albumId = albumId
            )

            if (!initResp.isSuccessful) {
                val errBody = initResp.errorBody()?.string() ?: "HTTP ${initResp.code()}"
                Log.e(tag, "Chunked init FAILED for ${photo.name}: $errBody")
                return PhotoSyncResult.Error(errBody)
            }

            val initBody = initResp.body()
            if (initBody == null || initBody.status != "success") {
                return PhotoSyncResult.Error(initBody?.message ?: "Chunked upload init failed")
            }

            if (initBody.is_duplicate) {
                Log.i(tag, "Chunked init dedup hit for ${photo.name} (id=${initBody.id})")
                onProgress?.invoke(1f)
                localSyncDao.upsertUploaded(photo.uri.toString(), sha256, photo.size)
                com.niccher.chege_photos_app.utils.UploadControlManager.recordUploadedItem(photo)
                photosRefreshTrigger.tryEmit(Unit)
                return PhotoSyncResult.Success
            }

            uploadId = initBody.upload_id
                ?: return PhotoSyncResult.Error("Server did not return upload_id")
            val chunkSize = initBody.chunk_size.coerceAtLeast(5_242_880L)
            val totalParts = initBody.total_parts.coerceAtLeast(1)

            var completedBytes = 0L
            for (partNumber in 1..totalParts) {
                val offset = (partNumber - 1).toLong() * chunkSize
                val partLen = kotlin.math.min(chunkSize, photo.size - offset)
                if (partLen <= 0L) break

                var partSucceeded = false
                var lastPartErr = "Part $partNumber failed"

                for (attempt in 1..3) {
                    try {
                        val preferOriginalUri = com.niccher.chege_photos_app.utils.MediaLocationUtils.isMediaStoreUri(photo.uri)
                        val sliceBody = com.niccher.chege_photos_app.utils.ChunkSliceRequestBody(
                            file = if (preferOriginalUri) null else photo.file?.takeIf { it.exists() },
                            contentResolver = context.contentResolver,
                            uri = photo.uri,
                            offset = offset,
                            length = partLen,
                            context = context
                        )
                        val monitoredBody = if (onProgress != null) {
                            com.niccher.chege_photos_app.utils.ProgressRequestBody(sliceBody) { partFraction ->
                                val liveBytes = completedBytes + (partLen * partFraction).toLong()
                                onProgress((liveBytes.toFloat() / photo.size.toFloat()).coerceIn(0f, 0.99f))
                            }
                        } else {
                            sliceBody
                        }

                        val partResp = service.uploadChunkPart(uploadId, partNumber, monitoredBody)
                        if (partResp.isSuccessful && partResp.body()?.status == "success") {
                            partSucceeded = true
                            break
                        }

                        val code = partResp.code()
                        lastPartErr = partResp.errorBody()?.string() ?: "HTTP $code on part $partNumber"
                        if (code in 400..499 && code != 429) {
                            break // Do not retry non-rate-limit 4xx
                        }
                    } catch (ce: kotlinx.coroutines.CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        lastPartErr = "${e::class.java.simpleName}: ${e.localizedMessage ?: "part error"}"
                        Log.w(tag, "Part $partNumber/$totalParts attempt $attempt failed: $lastPartErr")
                    }

                    if (attempt < 3) {
                        kotlinx.coroutines.delay(1000L * (1L shl (attempt - 1)))
                    }
                }

                if (!partSucceeded) {
                    try {
                        service.abortChunkedUpload(uploadId)
                    } catch (_: Exception) {
                    }
                    return PhotoSyncResult.Error(lastPartErr)
                }

                completedBytes += partLen
                onProgress?.invoke((completedBytes.toFloat() / photo.size.toFloat()).coerceIn(0f, 0.99f))
            }

            val completeResp = service.completeChunkedUpload(uploadId)
            if (!completeResp.isSuccessful) {
                val errBody = completeResp.errorBody()?.string() ?: "HTTP ${completeResp.code()}"
                return PhotoSyncResult.Error(errBody)
            }

            val completeBody = completeResp.body()
            if (completeBody?.status != "success") {
                return PhotoSyncResult.Error(completeBody?.messageText ?: "Chunked complete failed")
            }

            onProgress?.invoke(1f)
            if (sha256 != null) {
                try {
                    val photoId = completeBody.id?.toString() ?: java.util.UUID.randomUUID().toString()
                    val localMeta = if (mime.startsWith("image/")) {
                        com.niccher.chege_photos_app.utils.ExifMetadataExtractor.extractFromLocal(context, photo.uri, photo.file)
                    } else null
                    val cachedPhoto = com.niccher.chege_photos_app.models.CachedPhoto(
                        id = photoId,
                        filename = photo.name,
                        path = photo.file?.absolutePath ?: photo.uri.toString(),
                        thumbnail_path = null,
                        size = photo.size.toString(),
                        taken_at = localMeta?.capturedDateTime?.replaceFirst(':', '-')?.replaceFirst(':', '-')
                            ?: java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date()),
                        width = localMeta?.width,
                        height = localMeta?.height,
                        latitude = localMeta?.latitude?.toString(),
                        longitude = localMeta?.longitude?.toString(),
                        exif_data = localMeta?.let { com.niccher.chege_photos_app.utils.ExifMetadataExtractor.toExifJson(it) },
                        mime_type = mime,
                        is_favorite = 0,
                        album_id = albumId?.toIntOrNull(),
                        created_at = null,
                        updated_at = null,
                        sha256 = sha256
                    )
                    photoDao.insertPhotos(listOf(cachedPhoto))
                } catch (e: Exception) {
                    Log.w(tag, "Failed to cache chunked photo locally: ${e.message}")
                }
            }

            localSyncDao.upsertUploaded(photo.uri.toString(), sha256, photo.size)
            com.niccher.chege_photos_app.utils.UploadControlManager.recordUploadedItem(photo)
            photosRefreshTrigger.tryEmit(Unit)
            Log.i(tag, "Chunked upload SUCCESS: ${photo.name} ($totalParts parts, id=${completeBody.id})")
            return PhotoSyncResult.Success
        } catch (ce: kotlinx.coroutines.CancellationException) {
            if (uploadId != null) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    try {
                        service.abortChunkedUpload(uploadId)
                    } catch (_: Exception) {
                    }
                }
            }
            throw ce
        } catch (e: Exception) {
            if (uploadId != null) {
                try {
                    service.abortChunkedUpload(uploadId)
                } catch (_: Exception) {
                }
            }
            lastServerCheckFailureTime = System.currentTimeMillis()
            Log.e(tag, "Chunked upload EXCEPTION for ${photo.name}: ${e.localizedMessage}", e)
            return PhotoSyncResult.Error("${e::class.java.simpleName}: ${e.localizedMessage ?: "Unknown exception"}")
        }
    }

    private suspend fun saveOfflineAction(photoId: String, type: String) {
        try {
            offlineActionDao.insertAction(
                com.niccher.chege_photos_app.models.OfflineAction(
                    photoId = photoId,
                    actionType = type
                )
            )
            Log.d("PhotoRepository", "Saved offline action: $type for photo $photoId")
        } catch (e: Exception) {
            Log.e("PhotoRepository", "Failed to save offline action: ${e.localizedMessage}")
        }
    }

    suspend fun deletePhoto(id: String): Boolean {
        // Immediate local delete
        photoDao.deleteById(id)
        return try {
            val response = ApiClient.getPhotoService(context).deletePhoto(id)
            if (response.isSuccessful) {
                true
            } else {
                saveOfflineAction(id, "DELETE")
                false
            }
        } catch (e: Exception) {
            saveOfflineAction(id, "DELETE")
            false
        }
    }

    suspend fun restorePhoto(id: String): Boolean {
        return try {
            val response = ApiClient.getPhotoService(context).restorePhoto(id)
            if (response.isSuccessful) {
                true
            } else {
                saveOfflineAction(id, "RESTORE")
                false
            }
        } catch (e: Exception) {
            saveOfflineAction(id, "RESTORE")
            false
        }
    }

    suspend fun emptyTrash(): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = ApiClient.getPhotoService(context).emptyTrash()
            response.isSuccessful && response.body()?.status == "success"
        } catch (e: Exception) {
            Log.e("PhotoRepository", "Failed to empty trash", e)
            false
        }
    }

    suspend fun archivePhoto(id: String): Boolean {
        // Immediate local archive (delete from main gallery feed cache)
        photoDao.deleteById(id)
        return try {
            val response = ApiClient.getPhotoService(context).archivePhoto(id)
            if (response.isSuccessful) {
                true
            } else {
                saveOfflineAction(id, "ARCHIVE")
                false
            }
        } catch (e: Exception) {
            saveOfflineAction(id, "ARCHIVE")
            false
        }
    }

    suspend fun favoritePhoto(id: String): Boolean {
        // Immediate local favorite toggle
        photoDao.getPhotoById(id)?.let { cached ->
            val newFav = if (cached.is_favorite == 1) 0 else 1
            photoDao.insertPhotos(listOf(cached.copy(is_favorite = newFav)))
        }
        return try {
            val response = ApiClient.getPhotoService(context).favoritePhoto(id)
            if (response.isSuccessful) {
                true
            } else {
                val isNowFav = photoDao.getPhotoById(id)?.is_favorite ?: 1
                val type = if (isNowFav == 1) "FAVORITE" else "UNFAVORITE"
                saveOfflineAction(id, type)
                false
            }
        } catch (e: Exception) {
            val isNowFav = photoDao.getPhotoById(id)?.is_favorite ?: 1
            val type = if (isNowFav == 1) "FAVORITE" else "UNFAVORITE"
            saveOfflineAction(id, type)
            false
        }
    }

    suspend fun createAlbum(name: String, description: String?): Boolean {
        return try {
            ApiClient.getPhotoService(context).createAlbum(name, description).isSuccessful
        } catch (e: Exception) {
            false
        }
    }

    suspend fun updateAlbum(id: String, name: String, description: String?): Boolean {
        return try {
            ApiClient.getPhotoService(context).updateAlbum(id, name, description).isSuccessful
        } catch (e: Exception) {
            false
        }
    }

    suspend fun deleteAlbum(id: String): Boolean {
        return try {
            ApiClient.getPhotoService(context).deleteAlbum(id).isSuccessful
        } catch (e: Exception) {
            false
        }
    }

    suspend fun addPhotoToAlbum(albumId: String, photoId: String): Boolean {
        return try {
            ApiClient.getPhotoService(context).addPhotoToAlbum(albumId, photoId).isSuccessful
        } catch (e: Exception) {
            false
        }
    }
}
