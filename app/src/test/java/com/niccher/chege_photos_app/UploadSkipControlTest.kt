package com.niccher.chege_photos_app

import com.niccher.chege_photos_app.utils.ActiveUploadItem
import com.niccher.chege_photos_app.utils.SkipCurrentUploadException
import com.niccher.chege_photos_app.utils.UploadControlManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadSkipControlTest {

    @After
    fun tearDown() {
        UploadControlManager.updateActiveProgress(null)
        UploadControlManager.clearSkippedItems()
    }

    @Test
    fun skipCurrentUploadCancelsOnlyActiveFileJobAndContinuesBatch() = runBlocking {
        val uri1 = "content://media/external/video/media/101"
        val uri2 = "content://media/external/images/media/102"
        val startedFile1 = CompletableDeferred<Unit>()
        var file1WasCancelledWithSkip = false
        var file2Completed = false

        // Simulate worker loop across 2 files
        val workerJob = launch {
            // File 1: large video gets skipped mid-transfer
            UploadControlManager.updateActiveProgress(
                ActiveUploadItem(
                    uri = uri1,
                    name = "big_video.mp4",
                    size = 300_000_000L,
                    fileProgress = 0.2f,
                    overallProgress = 0.1f,
                    currentIndex = 1,
                    totalCount = 2,
                    isManual = true
                )
            )
            coroutineScope {
                val fileJob: Job = launch {
                    try {
                        startedFile1.complete(Unit)
                        delay(60_000L) // simulated long upload
                    } catch (e: SkipCurrentUploadException) {
                        file1WasCancelledWithSkip = (e.skippedUri == uri1)
                        throw e
                    }
                }
                UploadControlManager.registerActiveFileJob(uri1, fileJob)
                try {
                    fileJob.join()
                } finally {
                    UploadControlManager.clearActiveFileJob(uri1, fileJob)
                }
            }
            assertTrue("Expected skip request to be consumed for file 1", UploadControlManager.consumeSkipRequest(uri1))

            // File 2: next photo immediately runs and succeeds
            assertFalse(UploadControlManager.consumeSkipRequest(uri2))
            file2Completed = true
        }

        startedFile1.await()
        val skippedName = UploadControlManager.skipCurrentUpload()
        assertEquals("big_video.mp4", skippedName)

        workerJob.join()
        assertTrue("Active file job should have been cancelled with SkipCurrentUploadException", file1WasCancelledWithSkip)
        assertTrue("Worker loop should have continued and completed file 2", file2Completed)
    }
}
