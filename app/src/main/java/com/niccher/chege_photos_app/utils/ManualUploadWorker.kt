package com.niccher.chege_photos_app.utils

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.niccher.chege_photos_app.repository.LocalPhoto
import com.niccher.chege_photos_app.repository.PhotoRepository
import com.niccher.chege_photos_app.repository.PhotoSyncResult
import java.io.File
import com.niccher.chege_photos_app.showPausedUploadNotification
import com.niccher.chege_photos_app.showUploadNotification
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch


import android.os.PowerManager
import android.content.pm.ServiceInfo
import androidx.work.ForegroundInfo
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OutOfQuotaPolicy
import com.niccher.chege_photos_app.formatFileSize

class ManualUploadWorker(
    private val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    companion object {
        private const val TAG = "ManualUploadWorker"

        fun enqueue(
            context: Context,
            photos: List<LocalPhoto>,
            albumId: String? = null,
            bucketName: String? = null
        ) {
            if (photos.isEmpty()) return

            // Explicit manual upload resumes uploading and clears any stale paused queue
            val appContext = context.applicationContext
            SessionManager(appContext).setUploadsPaused(false)
            UploadControlManager.clearPausedManualQueue(appContext)
            UploadControlManager.syncState(appContext)

            val totalBytes = photos.sumOf { it.size }
            val queueDir = File(context.cacheDir, "upload_queues").apply { mkdirs() }
            val queueFile = File(queueDir, "queue_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(6)}.json")
            val jsonArray = org.json.JSONArray()
            for (photo in photos) {
                val obj = org.json.JSONObject().apply {
                    put("uri", photo.uri.toString())
                    put("filePath", photo.file?.absolutePath ?: "")
                    put("name", photo.name)
                    put("size", photo.size)
                    put("folder", photo.folderName)
                }
                jsonArray.put(obj)
            }
            queueFile.writeText(jsonArray.toString())

            val inputData = workDataOf(
                "queue_file" to queueFile.absolutePath,
                "album_id" to albumId,
                "bucket_name" to bucketName,
                "total_bytes" to totalBytes
            )

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val workRequest = androidx.work.OneTimeWorkRequestBuilder<ManualUploadWorker>()
                .setInputData(inputData)
                .setConstraints(constraints)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()

            androidx.work.WorkManager.getInstance(context).enqueueUniqueWork(
                "ChegePhotosManualUpload",
                androidx.work.ExistingWorkPolicy.REPLACE,
                workRequest
            )
            Log.d(TAG, "Enqueued ${photos.size} manual upload items ($totalBytes bytes) for bucket: $bucketName")
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val totalBytes = inputData.getLong("total_bytes", 0L)
        val bucketName = inputData.getString("bucket_name") ?: "Photos"
        return createForegroundInfo(
            current = 0,
            total = 0,
            uploadedBytes = 0L,
            totalBytes = totalBytes,
            currentFileName = null,
            bucketName = bucketName
        )
    }

    private fun createForegroundInfo(
        current: Int,
        total: Int,
        uploadedBytes: Long,
        totalBytes: Long,
        currentFileName: String?,
        bucketName: String?
    ): ForegroundInfo {
        val channelId = "chege_photos_sync_v2"
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val systemNotificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
            if (systemNotificationManager != null && systemNotificationManager.getNotificationChannel(channelId) == null) {
                val channel = android.app.NotificationChannel(
                    channelId,
                    "Photo Sync",
                    android.app.NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Live notifications for photo uploads and background sync"
                    setShowBadge(false)
                }
                systemNotificationManager.createNotificationChannel(channel)
            }
        }

        val percentage = if (totalBytes > 0) {
            ((uploadedBytes.toDouble() / totalBytes) * 100).toInt().coerceIn(0, 100)
        } else if (total > 0) {
            ((current.toDouble() / total) * 100).toInt().coerceIn(0, 100)
        } else 0

        val targetLabel = if (!bucketName.isNullOrBlank() && bucketName != "All") bucketName else "Photos"
        val bytesInfo = if (totalBytes > 0) {
            val remainingBytes = (totalBytes - uploadedBytes).coerceAtLeast(0L)
            "${formatFileSize(uploadedBytes)} of ${formatFileSize(totalBytes)} (${formatFileSize(remainingBytes)} left)"
        } else {
            "$percentage%"
        }
        val fileDetail = if (!currentFileName.isNullOrBlank()) " • $currentFileName" else ""

        val notification = androidx.core.app.NotificationCompat.Builder(context, channelId)
            .setSmallIcon(com.niccher.chege_photos_app.R.drawable.ic_sync_notification)
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentTitle(if (total > 0) "Syncing $targetLabel ($current of $total)" else "Preparing sync for $targetLabel...")
            .setContentText("$bytesInfo$fileDetail")
            .setSubText("$percentage%")
            .setProgress(100, percentage, false)
            .addAction(
                android.R.drawable.ic_media_pause,
                "Pause",
                UploadActionReceiver.pausePendingIntent(context)
            )
            .addAction(
                android.R.drawable.ic_media_next,
                "Skip",
                UploadActionReceiver.skipPendingIntent(context)
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Cancel",
                UploadActionReceiver.cancelPendingIntent(context)
            )
            .build()

        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            ForegroundInfo(
                1001,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(1001, notification)
        }
    }

    override suspend fun doWork(): Result {
        Log.d(TAG, "Starting manual background upload worker...")

        try {
            setForeground(getForegroundInfo())
        } catch (e: Exception) {
            Log.w(TAG, "Failed to setForeground for upload worker: ${e.message}")
        }

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ChegePhotos:ManualUploadWakeLock")?.apply {
            setReferenceCounted(false)
            acquire(60 * 60 * 1000L) // 1 hour max safety limit
        }

        val sessionManager = SessionManager(context)
        if (!sessionManager.isLoggedIn()) {
            Log.d(TAG, "User not logged in. Aborting manual upload.")
            try { if (wakeLock?.isHeld == true) wakeLock.release() } catch (_: Exception) {}
            return Result.failure()
        }

        try {
            val photosToUpload = mutableListOf<LocalPhoto>()
            val queueFilePath = inputData.getString("queue_file")
            val albumId = inputData.getString("album_id")
            val bucketName = inputData.getString("bucket_name") ?: "Photos"

            if (queueFilePath != null) {
                val qFile = File(queueFilePath)
                if (qFile.exists()) {
                    try {
                        val content = qFile.readText()
                        val jsonArray = org.json.JSONArray(content)
                        for (i in 0 until jsonArray.length()) {
                            val obj = jsonArray.getJSONObject(i)
                            val uriStr = obj.optString("uri")
                            val pathStr = obj.optString("filePath").takeIf { it.isNotBlank() }
                            val name = obj.optString("name", "photo_$i.jpg")
                            val size = obj.optLong("size", 0L)
                            val folder = obj.optString("folder", "Other")
                            photosToUpload.add(
                                LocalPhoto(
                                    uri = Uri.parse(uriStr),
                                    file = pathStr?.let { File(it) },
                                    name = name,
                                    size = size,
                                    folderName = folder
                                )
                            )
                        }
                        // Clean up temporary queue file
                        qFile.delete()
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to parse queue file: ${e.message}", e)
                    }
                }
            }

            // Fallback for direct array parameters (legacy / small payloads)
            if (photosToUpload.isEmpty()) {
                val uris = inputData.getStringArray("uris") ?: emptyArray()
                val filePaths = inputData.getStringArray("file_paths") ?: emptyArray()
                val names = inputData.getStringArray("names") ?: emptyArray()
                val sizes = inputData.getLongArray("sizes") ?: longArrayOf()
                for (i in uris.indices) {
                    val uriStr = uris[i]
                    val pathStr = filePaths.getOrNull(i)
                    val name = names.getOrNull(i) ?: "photo_$i.jpg"
                    val size = sizes.getOrNull(i) ?: 0L
                    photosToUpload.add(
                        LocalPhoto(
                            uri = Uri.parse(uriStr),
                            file = if (!pathStr.isNullOrBlank()) File(pathStr) else null,
                            name = name,
                            size = size
                        )
                    )
                }
            }

            val total = photosToUpload.size
            if (total == 0) {
                Log.d(TAG, "No photos provided to upload.")
                return Result.success()
            }

            if (sessionManager.isUploadsPaused()) {
                Log.d(TAG, "Uploads are paused before batch start. Saving $total items for resume.")
                UploadControlManager.savePausedManualQueue(context, photosToUpload, albumId, bucketName)
                showPausedUploadNotification(context, uploadedCount = 0, totalCount = total)
                return Result.success(
                    workDataOf(
                        "paused" to true,
                        "succeeded" to 0,
                        "failed" to 0,
                        "total" to total
                    )
                )
            }

            val totalBytes = inputData.getLong("total_bytes", photosToUpload.sumOf { it.size }).let {
                if (it <= 0L) photosToUpload.sumOf { p -> p.size } else it
            }

            Log.d(TAG, "Queueing upload of $total manual items ($totalBytes bytes) for bucket: $bucketName.")
            val repository = PhotoRepository(context)
            if (!repository.isServerReachable()) {
                Log.w(TAG, "Server is currently unreachable. Pausing manual upload.")
                return Result.retry()
            }

            var successCount = 0
            var failedCount = 0
            var consecutiveNetworkFailures = 0
            var uploadedBytes = 0L
            var currentIndex = 0
            UploadControlManager.updatePendingQueue(photosToUpload)
            
            // Show initial notification
            showUploadNotification(
                context = context,
                current = 0,
                total = total,
                uploadedBytes = 0L,
                totalBytes = totalBytes,
                isFinished = false,
                failedCount = 0,
                currentFileName = null,
                bucketName = bucketName
            )

            try {
            for ((i, localPhoto) in photosToUpload.withIndex()) {
                currentIndex = i
                if (isStopped || sessionManager.isUploadsPaused()) {
                    if (sessionManager.isUploadsPaused()) {
                        val remaining = photosToUpload.drop(i)
                        Log.d(TAG, "Manual upload paused by user ($successCount/$total uploaded, ${remaining.size} remaining).")
                        UploadControlManager.savePausedManualQueue(context, remaining, albumId, bucketName)
                        showPausedUploadNotification(context, uploadedCount = successCount, totalCount = total)
                        return Result.success(
                            workDataOf(
                                "paused" to true,
                                "succeeded" to successCount,
                                "failed" to failedCount,
                                "total" to total
                            )
                        )
                    }
                    Log.d(TAG, "Upload worker was stopped/cancelled.")
                    val unattempted = (total - (successCount + failedCount)).coerceAtLeast(0)
                    showUploadNotification(
                        context = context,
                        current = successCount,
                        total = total,
                        uploadedBytes = uploadedBytes,
                        totalBytes = totalBytes,
                        isFinished = true,
                        failedCount = failedCount + unattempted,
                        bucketName = bucketName
                    )
                    return Result.failure()
                }

                val name = localPhoto.name
                val photoSize = localPhoto.size

                // Update progress in database / state
                val baseOverall = if (totalBytes > 0) (uploadedBytes.toFloat() / totalBytes) else (i.toFloat() / total)
                UploadControlManager.updateActiveProgress(
                    ActiveUploadItem(
                        uri = localPhoto.uri.toString(),
                        name = name,
                        size = photoSize,
                        fileProgress = 0f,
                        overallProgress = baseOverall,
                        currentIndex = i + 1,
                        totalCount = total,
                        isManual = true
                    )
                )
                setProgress(workDataOf(
                    "current" to (successCount + failedCount),
                    "total" to total,
                    "progress" to baseOverall,
                    "current_name" to name,
                    "status" to "uploading"
                ))

                // Show updated notification for current item
                showUploadNotification(
                    context = context,
                    current = i + 1,
                    total = total,
                    uploadedBytes = uploadedBytes,
                    totalBytes = totalBytes,
                    isFinished = false,
                    failedCount = failedCount,
                    currentFileName = name,
                    bucketName = bucketName
                )

                // Sync the photo inside a per-file cancellable child job so "Skip" aborts only this item
                var lastProgressNotifyTime = 0L
                val uriStr = localPhoto.uri.toString()
                var syncResult: PhotoSyncResult? = null
                var wasSkipped = false

                if (UploadControlManager.consumeSkipRequest(uriStr)) {
                    wasSkipped = true
                } else {
                    coroutineScope {
                        val fileJob = launch {
                            syncResult = repository.syncPhoto(localPhoto, albumId = albumId) { progress ->
                                val inProgressBytes = (photoSize * progress).toLong()
                                val liveBytes = uploadedBytes + inProgressBytes
                                val overallProgress = if (totalBytes > 0) (liveBytes.toFloat() / totalBytes) else (i.toFloat() + progress) / total
                                UploadControlManager.updateActiveProgress(
                                    ActiveUploadItem(
                                        uri = uriStr,
                                        name = name,
                                        size = photoSize,
                                        fileProgress = progress,
                                        overallProgress = overallProgress,
                                        currentIndex = i + 1,
                                        totalCount = total,
                                        isManual = true
                                    )
                                )
                                setProgressAsync(workDataOf(
                                    "current" to (successCount + failedCount),
                                    "total" to total,
                                    "progress" to overallProgress,
                                    "current_name" to name,
                                    "status" to "uploading"
                                ))
                                val now = System.currentTimeMillis()
                                if (now - lastProgressNotifyTime >= 600L) {
                                    lastProgressNotifyTime = now
                                    showUploadNotification(
                                        context = context,
                                        current = i + 1,
                                        total = total,
                                        uploadedBytes = liveBytes,
                                        totalBytes = totalBytes,
                                        isFinished = false,
                                        failedCount = failedCount,
                                        currentFileName = name,
                                        bucketName = bucketName
                                    )
                                }
                            }
                        }
                        UploadControlManager.registerActiveFileJob(uriStr, fileJob)
                        try {
                            fileJob.join()
                        } finally {
                            UploadControlManager.clearActiveFileJob(uriStr, fileJob)
                        }
                    }
                    if (UploadControlManager.consumeSkipRequest(uriStr)) {
                        wasSkipped = true
                    }
                }

                if (wasSkipped) {
                    Log.i(TAG, "Skipped $name for this batch; advancing to next item.")
                    UploadControlManager.recordSkippedItem(localPhoto)
                    currentIndex = i + 1
                    continue
                }

                if (syncResult is PhotoSyncResult.Success) {
                    successCount++
                    uploadedBytes += photoSize
                    consecutiveNetworkFailures = 0
                    sessionManager.updateLastUpload()
                    currentIndex = i + 1
                } else {
                    failedCount++
                    currentIndex = i + 1
                    val errMsg = (syncResult as? PhotoSyncResult.Error)?.message ?: "Unknown error"
                    Log.e(TAG, "Failed to sync photo $name ($failedCount failed so far): $errMsg")
                    
                    val isNetworkDown = errMsg.contains("ConnectException", ignoreCase = true) ||
                                       errMsg.contains("UnknownHostException", ignoreCase = true) ||
                                       errMsg.contains("SocketTimeoutException", ignoreCase = true)
                    if (isNetworkDown) {
                        consecutiveNetworkFailures++
                        if (consecutiveNetworkFailures >= 3) {
                            Log.w(TAG, "3 consecutive network dropouts. Pausing batch to retry later.")
                            val unattempted = (total - (successCount + failedCount)).coerceAtLeast(0)
                            showUploadNotification(
                                context = context,
                                current = successCount,
                                total = total,
                                uploadedBytes = uploadedBytes,
                                totalBytes = totalBytes,
                                isFinished = true,
                                failedCount = failedCount + unattempted,
                                bucketName = bucketName
                            )
                            return Result.retry()
                        }
                    } else {
                        consecutiveNetworkFailures = 0
                    }
                }
            }
            } catch (ce: CancellationException) {
                if (sessionManager.isUploadsPaused()) {
                    val remaining = photosToUpload.drop(currentIndex)
                    Log.d(TAG, "Manual upload cancelled due to pause; saving ${remaining.size} remaining item(s).")
                    UploadControlManager.savePausedManualQueue(context, remaining, albumId, bucketName)
                    showPausedUploadNotification(context, uploadedCount = successCount, totalCount = total)
                }
                throw ce
            }

            UploadControlManager.updateActiveProgress(null)
            UploadControlManager.updatePendingQueue(emptyList())
            UploadControlManager.clearPausedManualQueue(context)

            // Show finished notification with exact success and failure counts
            showUploadNotification(
                context = context,
                current = successCount,
                total = total,
                uploadedBytes = uploadedBytes,
                totalBytes = totalBytes,
                isFinished = true,
                failedCount = failedCount,
                bucketName = bucketName
            )
            
            Log.d(TAG, "Background upload complete: $successCount succeeded, $failedCount failed out of $total items.")
            
            return Result.success(workDataOf(
                "succeeded" to successCount,
                "failed" to failedCount,
                "total" to total,
                "uploaded_bytes" to uploadedBytes,
                "total_bytes" to totalBytes
            ))
        } finally {
            UploadControlManager.updateActiveProgress(null)
            try {
                if (wakeLock?.isHeld == true) {
                    wakeLock.release()
                }
            } catch (_: Exception) {}
        }
    }
}
