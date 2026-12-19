package com.niccher.chege_photos_app.utils

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.niccher.chege_photos_app.repository.PhotoRepository
import com.niccher.chege_photos_app.repository.PhotoSyncResult
import com.niccher.chege_photos_app.showPausedUploadNotification
import com.niccher.chege_photos_app.showUploadNotification
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

class SyncWorker(
    private val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        Log.d("SyncWorker", "Starting background auto-sync work...")
        
        val sessionManager = SessionManager(context)
        if (!sessionManager.isLoggedIn()) {
            Log.d("SyncWorker", "User not logged in. Skipping auto-sync.")
            return Result.success()
        }
        if (sessionManager.isUploadsPaused()) {
            Log.d("SyncWorker", "Uploads are paused. Skipping auto-sync.")
            return Result.success()
        }

        val repository = PhotoRepository(context)
        if (!repository.isServerReachable()) {
            Log.w("SyncWorker", "Server is currently unreachable. Pausing auto-sync.")
            return Result.retry()
        }

        var successCount = 0
        var total = 0
        return try {
            val allPhotos = repository.getLocalPhotos()
            val allowedFolders = sessionManager.getBackupFolders()
            val localPhotos = allPhotos.filter {
                !it.isUploaded && (allowedFolders.isEmpty() || it.folderName in allowedFolders)
            }
            total = localPhotos.size
            val totalBytes = localPhotos.sumOf { it.size }
            Log.d("SyncWorker", "Found $total fresh local photos ($totalBytes bytes) to sync (out of ${allPhotos.size} total).")
            
            if (total == 0) {
                Log.d("SyncWorker", "No fresh photos require auto-sync. All photos up to date.")
                return Result.success()
            }

            var uploadedBytes = 0L
            UploadControlManager.updatePendingQueue(localPhotos)

            showUploadNotification(
                context = context,
                current = 0,
                total = total,
                uploadedBytes = 0L,
                totalBytes = totalBytes,
                isFinished = false,
                currentFileName = null,
                bucketName = "All"
            )
            
            for ((index, photo) in localPhotos.withIndex()) {
                if (isStopped || sessionManager.isUploadsPaused()) {
                    if (sessionManager.isUploadsPaused()) {
                        Log.d("SyncWorker", "Auto-sync paused by user after $successCount/$total items.")
                        showPausedUploadNotification(context, uploadedCount = successCount, totalCount = total)
                        return Result.success()
                    }
                    Log.d("SyncWorker", "Sync worker was cancelled.")
                    showUploadNotification(
                        context = context,
                        current = successCount,
                        total = total,
                        uploadedBytes = uploadedBytes,
                        totalBytes = totalBytes,
                        isFinished = true,
                        bucketName = "All"
                    )
                    return Result.failure()
                }

                val photoSize = photo.size
                val baseOverall = if (totalBytes > 0) (uploadedBytes.toFloat() / totalBytes) else (index.toFloat() / total)
                UploadControlManager.updateActiveProgress(
                    ActiveUploadItem(
                        uri = photo.uri.toString(),
                        name = photo.name,
                        size = photoSize,
                        fileProgress = 0f,
                        overallProgress = baseOverall,
                        currentIndex = index + 1,
                        totalCount = total,
                        isManual = false
                    )
                )
                setProgressAsync(
                    workDataOf(
                        "current" to successCount,
                        "total" to total,
                        "progress" to baseOverall,
                        "current_name" to photo.name,
                        "status" to "uploading"
                    )
                )
                showUploadNotification(
                    context = context,
                    current = index + 1,
                    total = total,
                    uploadedBytes = uploadedBytes,
                    totalBytes = totalBytes,
                    isFinished = false,
                    currentFileName = photo.name,
                    bucketName = "All"
                )

                // SyncPhoto inside a per-file cancellable child job so "Skip" aborts only this item
                val uriStr = photo.uri.toString()
                var syncResult: PhotoSyncResult? = null
                var wasSkipped = false

                if (UploadControlManager.consumeSkipRequest(uriStr)) {
                    wasSkipped = true
                } else {
                    coroutineScope {
                        val fileJob = launch {
                            syncResult = repository.syncPhoto(photo) { progress ->
                                val inProgressBytes = (photoSize * progress).toLong()
                                val liveBytes = uploadedBytes + inProgressBytes
                                val overallProgress = if (totalBytes > 0) (liveBytes.toFloat() / totalBytes) else ((index.toFloat() + progress) / total)
                                UploadControlManager.updateActiveProgress(
                                    ActiveUploadItem(
                                        uri = uriStr,
                                        name = photo.name,
                                        size = photoSize,
                                        fileProgress = progress,
                                        overallProgress = overallProgress,
                                        currentIndex = index + 1,
                                        totalCount = total,
                                        isManual = false
                                    )
                                )
                                setProgressAsync(
                                    workDataOf(
                                        "current" to successCount,
                                        "total" to total,
                                        "progress" to overallProgress,
                                        "current_name" to photo.name,
                                        "status" to "uploading"
                                    )
                                )
                                showUploadNotification(
                                    context = context,
                                    current = index + 1,
                                    total = total,
                                    uploadedBytes = liveBytes,
                                    totalBytes = totalBytes,
                                    isFinished = false,
                                    currentFileName = photo.name,
                                    bucketName = "All"
                                )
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
                    Log.i("SyncWorker", "Skipped ${photo.name} for this batch; advancing to next item.")
                    UploadControlManager.recordSkippedItem(photo)
                    continue
                }

                val finalResult = syncResult
                if (finalResult is PhotoSyncResult.Success) {
                    successCount++
                    uploadedBytes += photoSize
                    sessionManager.updateLastUpload()
                } else if (finalResult is PhotoSyncResult.Error && finalResult.message.contains("Server unreachable", ignoreCase = true)) {
                    Log.w("SyncWorker", "Connection lost mid-sync. Pausing batch.")
                    showUploadNotification(
                        context = context,
                        current = successCount,
                        total = total,
                        uploadedBytes = uploadedBytes,
                        totalBytes = totalBytes,
                        isFinished = true,
                        bucketName = "All"
                    )
                    return Result.retry()
                }
            }
            
            showUploadNotification(
                context = context,
                current = successCount,
                total = total,
                uploadedBytes = uploadedBytes,
                totalBytes = totalBytes,
                isFinished = true,
                bucketName = "All"
            )
            Log.d("SyncWorker", "Successfully synced $successCount photos.")
            UploadControlManager.updateActiveProgress(null)
            UploadControlManager.updatePendingQueue(emptyList())
            Result.success()
        } catch (ce: CancellationException) {
            UploadControlManager.updateActiveProgress(null)
            if (sessionManager.isUploadsPaused()) {
                Log.d("SyncWorker", "Auto-sync coroutine cancelled due to user pause ($successCount/$total).")
                showPausedUploadNotification(context, uploadedCount = successCount, totalCount = total)
            }
            throw ce
        } catch (e: Exception) {
            Log.e("SyncWorker", "Error during auto-sync: ${e.localizedMessage}", e)
            Result.retry()
        }
    }
}
