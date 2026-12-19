package com.niccher.chege_photos_app.utils

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.niccher.chege_photos_app.repository.LocalPhoto
import com.niccher.chege_photos_app.showPausedUploadNotification
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class SkipCurrentUploadException(val skippedUri: String) :
    CancellationException("Skipped current upload: $skippedUri")

data class PausedManualQueue(
    val photos: List<LocalPhoto>,
    val albumId: String?,
    val bucketName: String?
)

data class ActiveUploadItem(
    val uri: String,
    val name: String,
    val size: Long,
    val fileProgress: Float,
    val overallProgress: Float,
    val currentIndex: Int,
    val totalCount: Int,
    val isManual: Boolean
)

data class UploadedItemSummary(
    val uri: String,
    val name: String,
    val size: Long,
    val timestampMs: Long = System.currentTimeMillis()
)

object UploadControlManager {
    private const val TAG = "UploadControlManager"
    const val WORK_PERIODIC_SYNC = "ChegePhotosSyncWork"
    const val WORK_IMMEDIATE_SYNC = "ChegePhotosImmediateSync"
    const val WORK_MANUAL_UPLOAD = "ChegePhotosManualUpload"
    private const val PAUSED_QUEUE_FILENAME = "paused_manual_queue.json"

    private val _isPausedFlow = MutableStateFlow(false)
    val isPausedFlow: StateFlow<Boolean> = _isPausedFlow.asStateFlow()

    private val _pausedQueueCountFlow = MutableStateFlow(0)
    val pausedQueueCountFlow: StateFlow<Int> = _pausedQueueCountFlow.asStateFlow()

    private val _activeUploadFlow = MutableStateFlow<ActiveUploadItem?>(null)
    val activeUploadFlow: StateFlow<ActiveUploadItem?> = _activeUploadFlow.asStateFlow()

    private val _pendingQueueFlow = MutableStateFlow<List<LocalPhoto>>(emptyList())
    val pendingQueueFlow: StateFlow<List<LocalPhoto>> = _pendingQueueFlow.asStateFlow()

    private val _recentUploadsFlow = MutableStateFlow<List<UploadedItemSummary>>(emptyList())
    val recentUploadsFlow: StateFlow<List<UploadedItemSummary>> = _recentUploadsFlow.asStateFlow()

    private val _skippedItemsFlow = MutableStateFlow<List<LocalPhoto>>(emptyList())
    val skippedItemsFlow: StateFlow<List<LocalPhoto>> = _skippedItemsFlow.asStateFlow()

    private val skipLock = Any()
    private var activeFileJob: Job? = null
    private var activeFileUri: String? = null
    private val pendingSkipUris = HashSet<String>()

    fun registerActiveFileJob(uri: String, job: Job) {
        val shouldCancelImmediately = synchronized(skipLock) {
            activeFileUri = uri
            activeFileJob = job
            uri in pendingSkipUris
        }
        if (shouldCancelImmediately) {
            job.cancel(SkipCurrentUploadException(uri))
        }
    }

    fun clearActiveFileJob(uri: String, job: Job) {
        synchronized(skipLock) {
            if (activeFileJob === job || activeFileUri == uri) {
                activeFileJob = null
                activeFileUri = null
            }
        }
    }

    /**
     * Skips only the currently uploading photo/video for this batch and immediately cancels
     * its active HTTP transfer so the worker advances straight to the next item.
     * Returns the skipped filename if an active upload was targeted, or null if idle.
     */
    fun skipCurrentUpload(): String? {
        val currentName = _activeUploadFlow.value?.name
        val (targetUri, targetJob) = synchronized(skipLock) {
            val uri = activeFileUri ?: _activeUploadFlow.value?.uri
            if (uri != null) {
                pendingSkipUris.add(uri)
            }
            Pair(uri, activeFileJob)
        }
        if (targetUri != null) {
            try {
                Log.d(TAG, "Skip requested for active upload: ${currentName ?: targetUri}")
            } catch (_: Throwable) {
            }
            targetJob?.cancel(SkipCurrentUploadException(targetUri))
        }
        return currentName ?: targetUri
    }

    fun isSkipRequested(uri: String): Boolean {
        return synchronized(skipLock) { uri in pendingSkipUris }
    }

    fun consumeSkipRequest(uri: String): Boolean {
        return synchronized(skipLock) { pendingSkipUris.remove(uri) }
    }

    fun recordSkippedItem(photo: LocalPhoto) {
        val current = _skippedItemsFlow.value
        _skippedItemsFlow.value = (listOf(photo) + current.filterNot { it.uri == photo.uri }).take(50)
        _pendingQueueFlow.value = _pendingQueueFlow.value.filterNot { it.uri == photo.uri }
    }

    fun removeSkippedItem(uri: Uri) {
        _skippedItemsFlow.value = _skippedItemsFlow.value.filterNot { it.uri == uri }
    }

    fun clearSkippedItems() {
        _skippedItemsFlow.value = emptyList()
        synchronized(skipLock) { pendingSkipUris.clear() }
    }

    fun updateActiveProgress(item: ActiveUploadItem?) {
        _activeUploadFlow.value = item
    }

    fun updatePendingQueue(items: List<LocalPhoto>) {
        _pendingQueueFlow.value = items
    }

    fun recordUploadedItem(photo: LocalPhoto) {
        val summary = UploadedItemSummary(
            uri = photo.uri.toString(),
            name = photo.name,
            size = photo.size
        )
        val current = _recentUploadsFlow.value
        _recentUploadsFlow.value = (listOf(summary) + current.filterNot { it.uri == summary.uri }).take(100)
        _pendingQueueFlow.value = _pendingQueueFlow.value.filterNot { it.uri == photo.uri }
    }

    fun peekPausedManualQueue(context: Context): List<LocalPhoto> {
        val file = pausedQueueFile(context)
        if (!file.exists()) return emptyList()
        return try {
            val root = JSONObject(file.readText())
            val items = root.optJSONArray("items") ?: JSONArray()
            val photos = mutableListOf<LocalPhoto>()
            for (i in 0 until items.length()) {
                val obj = items.getJSONObject(i)
                val uriStr = obj.optString("uri")
                if (uriStr.isBlank()) continue
                val pathStr = obj.optString("filePath").takeIf { it.isNotBlank() }
                photos.add(
                    LocalPhoto(
                        uri = Uri.parse(uriStr),
                        file = pathStr?.let { File(it) },
                        name = obj.optString("name", "photo_$i.jpg"),
                        size = obj.optLong("size", 0L),
                        folderName = obj.optString("folder", "Other")
                    )
                )
            }
            photos
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun syncState(context: Context) {
        val appContext = context.applicationContext
        _isPausedFlow.value = SessionManager(appContext).isUploadsPaused()
        val pausedItems = peekPausedManualQueue(appContext)
        _pausedQueueCountFlow.value = pausedItems.size
        if (_activeUploadFlow.value == null && pausedItems.isNotEmpty()) {
            _pendingQueueFlow.value = pausedItems
        }
    }

    private fun pausedQueueFile(context: Context): File {
        val dir = File(context.applicationContext.cacheDir, "upload_queues").apply { mkdirs() }
        return File(dir, PAUSED_QUEUE_FILENAME)
    }

    fun savePausedManualQueue(
        context: Context,
        remainingPhotos: List<LocalPhoto>,
        albumId: String? = null,
        bucketName: String? = null
    ) {
        val appContext = context.applicationContext
        if (remainingPhotos.isEmpty()) {
            clearPausedManualQueue(appContext)
            return
        }
        try {
            val items = JSONArray()
            for (photo in remainingPhotos) {
                items.put(
                    JSONObject().apply {
                        put("uri", photo.uri.toString())
                        put("filePath", photo.file?.absolutePath ?: "")
                        put("name", photo.name)
                        put("size", photo.size)
                        put("folder", photo.folderName)
                    }
                )
            }
            val root = JSONObject().apply {
                put("album_id", albumId ?: JSONObject.NULL)
                put("bucket_name", bucketName ?: JSONObject.NULL)
                put("items", items)
            }
            pausedQueueFile(appContext).writeText(root.toString())
            _pausedQueueCountFlow.value = remainingPhotos.size
            _pendingQueueFlow.value = remainingPhotos
            Log.d(TAG, "Saved ${remainingPhotos.size} remaining photo(s) to paused manual queue.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save paused manual queue: ${e.message}", e)
        }
    }

    fun readPausedQueueCount(context: Context): Int {
        val file = pausedQueueFile(context)
        if (!file.exists()) return 0
        return try {
            val root = JSONObject(file.readText())
            root.optJSONArray("items")?.length() ?: 0
        } catch (_: Exception) {
            0
        }
    }

    fun consumePausedManualQueue(context: Context): PausedManualQueue? {
        val file = pausedQueueFile(context)
        if (!file.exists()) {
            _pausedQueueCountFlow.value = 0
            return null
        }
        return try {
            val root = JSONObject(file.readText())
            val albumId = root.optString("album_id", "").takeIf { it.isNotBlank() && !root.isNull("album_id") }
            val bucketName = root.optString("bucket_name", "").takeIf { it.isNotBlank() && !root.isNull("bucket_name") }
            val items = root.optJSONArray("items") ?: JSONArray()
            val photos = mutableListOf<LocalPhoto>()
            for (i in 0 until items.length()) {
                val obj = items.getJSONObject(i)
                val uriStr = obj.optString("uri")
                if (uriStr.isBlank()) continue
                val pathStr = obj.optString("filePath").takeIf { it.isNotBlank() }
                photos.add(
                    LocalPhoto(
                        uri = Uri.parse(uriStr),
                        file = pathStr?.let { File(it) },
                        name = obj.optString("name", "photo_$i.jpg"),
                        size = obj.optLong("size", 0L),
                        folderName = obj.optString("folder", "Other")
                    )
                )
            }
            file.delete()
            _pausedQueueCountFlow.value = 0
            if (photos.isEmpty()) null else PausedManualQueue(photos, albumId, bucketName)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse paused manual queue: ${e.message}", e)
            file.delete()
            _pausedQueueCountFlow.value = 0
            null
        }
    }

    fun clearPausedManualQueue(context: Context) {
        val file = pausedQueueFile(context)
        if (file.exists()) {
            file.delete()
        }
        _pausedQueueCountFlow.value = 0
    }

    fun pauseUploading(context: Context, notifyUser: Boolean = true) {
        val appContext = context.applicationContext
        SessionManager(appContext).setUploadsPaused(true)
        _isPausedFlow.value = true
        _activeUploadFlow.value = null

        val workManager = WorkManager.getInstance(appContext)
        workManager.cancelUniqueWork(WORK_IMMEDIATE_SYNC)
        workManager.cancelUniqueWork(WORK_PERIODIC_SYNC)
        workManager.cancelUniqueWork(WORK_MANUAL_UPLOAD)

        if (notifyUser) {
            showPausedUploadNotification(appContext)
        } else {
            try {
                NotificationManagerCompat.from(appContext).cancel(1001)
            } catch (_: Exception) {}
        }
        Log.d(TAG, "All uploads paused and active upload workers cancelled.")
    }

    fun resumeUploading(context: Context, triggerImmediateAutoSync: Boolean = true): Boolean {
        val appContext = context.applicationContext
        val sessionManager = SessionManager(appContext)
        sessionManager.setUploadsPaused(false)
        _isPausedFlow.value = false

        try {
            NotificationManagerCompat.from(appContext).cancel(1001)
        } catch (_: Exception) {}

        scheduleBackgroundSync(appContext)

        val pausedManual = consumePausedManualQueue(appContext)
        if (pausedManual != null && pausedManual.photos.isNotEmpty()) {
            ManualUploadWorker.enqueue(
                context = appContext,
                photos = pausedManual.photos,
                albumId = pausedManual.albumId,
                bucketName = pausedManual.bucketName
            )
            Log.d(TAG, "Resumed paused manual upload queue (${pausedManual.photos.size} items).")
            return true
        }

        if (triggerImmediateAutoSync && sessionManager.isLoggedIn() && sessionManager.isBackupAutoEnabled()) {
            triggerImmediateBackup(appContext)
            Log.d(TAG, "Resumed uploading and triggered immediate auto-backup.")
            return true
        }

        Log.d(TAG, "Uploads resumed.")
        return false
    }

    fun cancelManualUpload(context: Context) {
        val appContext = context.applicationContext
        clearPausedManualQueue(appContext)
        _activeUploadFlow.value = null
        _pendingQueueFlow.value = emptyList()
        WorkManager.getInstance(appContext).cancelUniqueWork(WORK_MANUAL_UPLOAD)
        try {
            NotificationManagerCompat.from(appContext).cancel(1001)
        } catch (_: Exception) {}
    }

    fun scheduleBackgroundSync(context: Context) {
        val appContext = context.applicationContext
        val sessionManager = SessionManager(appContext)
        val workManager = WorkManager.getInstance(appContext)

        if (!sessionManager.isBackupAutoEnabled() || sessionManager.isUploadsPaused()) {
            workManager.cancelUniqueWork(WORK_PERIODIC_SYNC)
            Log.d(TAG, "Background auto-backup disabled or paused. Cancelled periodic work.")
            return
        }

        val netType = if (sessionManager.isBackupOnlyWifi()) {
            NetworkType.UNMETERED
        } else {
            NetworkType.CONNECTED
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(netType)
            .setRequiresCharging(sessionManager.isBackupOnlyCharging())
            .setRequiresBatteryNotLow(true)
            .build()

        val syncWorkRequest = PeriodicWorkRequestBuilder<SyncWorker>(
            15, TimeUnit.MINUTES,
            5, TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            WORK_PERIODIC_SYNC,
            ExistingPeriodicWorkPolicy.REPLACE,
            syncWorkRequest
        )
        Log.d(TAG, "Scheduled background auto-backup (15m interval) with current constraints.")
    }

    fun triggerImmediateBackup(context: Context): Boolean {
        val appContext = context.applicationContext
        val sessionManager = SessionManager(appContext)
        if (sessionManager.isUploadsPaused()) {
            Log.d(TAG, "Skipped immediate backup because uploads are paused.")
            return false
        }

        val workManager = WorkManager.getInstance(appContext)
        val netType = if (sessionManager.isBackupOnlyWifi()) {
            NetworkType.UNMETERED
        } else {
            NetworkType.CONNECTED
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(netType)
            .build()

        val oneTimeSync = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniqueWork(
            WORK_IMMEDIATE_SYNC,
            ExistingWorkPolicy.REPLACE,
            oneTimeSync
        )
        Log.d(TAG, "Enqueued immediate camera backup work.")
        return true
    }

    fun clearAllOnLogout(context: Context) {
        val appContext = context.applicationContext
        clearPausedManualQueue(appContext)
        _isPausedFlow.value = false
        val workManager = WorkManager.getInstance(appContext)
        workManager.cancelUniqueWork(WORK_IMMEDIATE_SYNC)
        workManager.cancelUniqueWork(WORK_PERIODIC_SYNC)
        workManager.cancelUniqueWork(WORK_MANUAL_UPLOAD)
        try {
            NotificationManagerCompat.from(appContext).cancel(1001)
        } catch (_: Exception) {}
    }
}
