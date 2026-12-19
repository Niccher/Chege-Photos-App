package com.niccher.chege_photos_app.utils

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.InputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Helpers for preserving original EXIF/GPS metadata on Android 10+ (API 29+) Scoped Storage.
 *
 * Without [Manifest.permission.ACCESS_MEDIA_LOCATION] and [MediaStore.setRequireOriginal],
 * Android's MediaProvider FUSE layer silently zeroes out EXIF GPS tags (latitude, longitude,
 * altitude, GPS timestamps) when an app opens media bytes.
 */
object MediaLocationUtils {
    private const val TAG = "MediaLocationUtils"

    fun hasMediaLocationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_MEDIA_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isMediaStoreUri(uri: Uri?): Boolean {
        return uri != null &&
            uri.scheme == ContentResolver.SCHEME_CONTENT &&
            uri.authority == MediaStore.AUTHORITY
    }

    /**
     * Wraps [uri] with [MediaStore.setRequireOriginal] when on API 29+, [uri] is a MediaStore URI,
     * and [Manifest.permission.ACCESS_MEDIA_LOCATION] is granted. Falls back safely to [uri].
     */
    fun resolveOriginalUri(context: Context, uri: Uri): Uri {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return uri
        if (!isMediaStoreUri(uri)) return uri
        if (!hasMediaLocationPermission(context)) {
            Log.w(TAG, "ACCESS_MEDIA_LOCATION not granted; Android may redact GPS EXIF for $uri")
            return uri
        }
        return try {
            MediaStore.setRequireOriginal(uri)
        } catch (e: UnsupportedOperationException) {
            Log.w(TAG, "setRequireOriginal unsupported for $uri: ${e.message}")
            uri
        } catch (e: SecurityException) {
            Log.w(TAG, "setRequireOriginal denied for $uri: ${e.message}")
            uri
        }
    }

    /**
     * Opens an [InputStream] requesting unredacted original bytes via [MediaStore.setRequireOriginal],
     * automatically falling back to the standard [uri] if the provider rejects the original-bytes flag.
     */
    fun openOriginalInputStream(context: Context, uri: Uri): InputStream? {
        val originalUri = resolveOriginalUri(context, uri)
        if (originalUri != uri) {
            try {
                context.contentResolver.openInputStream(originalUri)?.let { return it }
            } catch (e: UnsupportedOperationException) {
                Log.w(TAG, "Original InputStream unsupported for $uri, falling back: ${e.message}")
            } catch (e: SecurityException) {
                Log.w(TAG, "Original InputStream denied for $uri, falling back: ${e.message}")
            }
        }
        return context.contentResolver.openInputStream(uri)
    }

    /**
     * Opens a [ParcelFileDescriptor] requesting unredacted original bytes via
     * [MediaStore.setRequireOriginal], falling back to the standard [uri] if rejected.
     */
    fun openOriginalFileDescriptor(
        context: Context,
        uri: Uri,
        mode: String = "r"
    ): ParcelFileDescriptor? {
        val originalUri = resolveOriginalUri(context, uri)
        if (originalUri != uri) {
            try {
                context.contentResolver.openFileDescriptor(originalUri, mode)?.let { return it }
            } catch (e: UnsupportedOperationException) {
                Log.w(TAG, "Original FileDescriptor unsupported for $uri, falling back: ${e.message}")
            } catch (e: SecurityException) {
                Log.w(TAG, "Original FileDescriptor denied for $uri, falling back: ${e.message}")
            }
        }
        return context.contentResolver.openFileDescriptor(uri, mode)
    }

    /**
     * Parses an EXIF rational string (e.g. `"2505/1"`, `"18/10"`) or decimal string into a [Double].
     */
    fun parseRational(value: String?): Double? {
        val trimmed = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val slashIdx = trimmed.indexOf('/')
        if (slashIdx > 0) {
            val num = trimmed.substring(0, slashIdx).trim().toDoubleOrNull() ?: return null
            val den = trimmed.substring(slashIdx + 1).trim().toDoubleOrNull() ?: return null
            if (den == 0.0) return null
            return num / den
        }
        return trimmed.toDoubleOrNull()
    }

    /**
     * Parses EXIF `GPSAltitude` (meters, rational or decimal) and optional `GPSAltitudeRef`
     * (`"1"` / `"\u0001"` = below sea level, `"0"` / `"\u0000"` = above sea level).
     * Returns signed altitude in meters (negative = below sea level), or `null` if unavailable.
     */
    fun parseAltitudeMeters(altitudeRaw: String?, altitudeRefRaw: String? = null): Double? {
        val magnitude = parseRational(altitudeRaw) ?: return null
        if (magnitude.isNaN() || magnitude.isInfinite()) return null
        val refClean = altitudeRefRaw?.trim()
        val isBelowSeaLevel = refClean == "1" ||
            refClean == "\u0001" ||
            refClean?.equals("below sea level", ignoreCase = true) == true
        return if (isBelowSeaLevel) -abs(magnitude) else magnitude
    }

    /**
     * Formats altitude in meters for display in the Photo Information sheet.
     */
    fun formatAltitude(altitudeMeters: Double): String {
        val absVal = abs(altitudeMeters)
        val numberStr = if (abs(absVal - absVal.roundToLong()) < 0.05) {
            absVal.roundToLong().toString()
        } else {
            String.format(Locale.US, "%.1f", absVal)
        }
        return when {
            altitudeMeters < 0.0 -> "$numberStr m below sea level"
            else -> "$numberStr m above sea level"
        }
    }
}
