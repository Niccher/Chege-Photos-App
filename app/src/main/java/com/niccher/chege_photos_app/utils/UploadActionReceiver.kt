package com.niccher.chege_photos_app.utils

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Handles Pause / Resume / Cancel action button taps directly from the Android Notification Bar
 * without needing to bring the app UI to the foreground.
 */
class UploadActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        Log.d(TAG, "Received notification action: $action")
        when (action) {
            ACTION_PAUSE_UPLOAD -> UploadControlManager.pauseUploading(context, notifyUser = true)
            ACTION_RESUME_UPLOAD -> UploadControlManager.resumeUploading(context, triggerImmediateAutoSync = true)
            ACTION_SKIP_CURRENT -> UploadControlManager.skipCurrentUpload()
            ACTION_CANCEL_UPLOAD -> UploadControlManager.cancelManualUpload(context)
        }
    }

    companion object {
        private const val TAG = "UploadActionReceiver"
        const val ACTION_PAUSE_UPLOAD = "com.niccher.chege_photos_app.ACTION_PAUSE_UPLOAD"
        const val ACTION_RESUME_UPLOAD = "com.niccher.chege_photos_app.ACTION_RESUME_UPLOAD"
        const val ACTION_SKIP_CURRENT = "com.niccher.chege_photos_app.ACTION_SKIP_CURRENT"
        const val ACTION_CANCEL_UPLOAD = "com.niccher.chege_photos_app.ACTION_CANCEL_UPLOAD"

        private const val REQ_PAUSE = 4001
        private const val REQ_RESUME = 4002
        private const val REQ_CANCEL = 4003
        private const val REQ_SKIP = 4004

        fun skipPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context.applicationContext, UploadActionReceiver::class.java).apply {
                action = ACTION_SKIP_CURRENT
            }
            return PendingIntent.getBroadcast(
                context.applicationContext,
                REQ_SKIP,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun pausePendingIntent(context: Context): PendingIntent {
            val intent = Intent(context.applicationContext, UploadActionReceiver::class.java).apply {
                action = ACTION_PAUSE_UPLOAD
            }
            return PendingIntent.getBroadcast(
                context.applicationContext,
                REQ_PAUSE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun resumePendingIntent(context: Context): PendingIntent {
            val intent = Intent(context.applicationContext, UploadActionReceiver::class.java).apply {
                action = ACTION_RESUME_UPLOAD
            }
            return PendingIntent.getBroadcast(
                context.applicationContext,
                REQ_RESUME,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun cancelPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context.applicationContext, UploadActionReceiver::class.java).apply {
                action = ACTION_CANCEL_UPLOAD
            }
            return PendingIntent.getBroadcast(
                context.applicationContext,
                REQ_CANCEL,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
