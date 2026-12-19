package com.niccher.chege_photos_app.utils

import android.content.Context
import android.media.ExifInterface
import android.net.Uri
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class JpegExtendedHeaders(
    val colorProfile: String? = null,
    val isUltraHdr: Boolean = false,
    val gainMapLength: Int? = null
)

data class RichPhotoMetadata(
    val camera: String? = null,
    val software: String? = null,
    val iso: String? = null,
    val shutter: String? = null,
    val aperture: String? = null,
    val focalLength: String? = null,
    val exposureBias: String? = null,
    val flash: String? = null,
    val whiteBalance: String? = null,
    val meteringMode: String? = null,
    val digitalZoom: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val megapixels: Double? = null,
    val capturedDateTime: String? = null,
    val timezoneLabel: String? = null,
    val colorProfile: String? = null,
    val isUltraHdr: Boolean = false,
    val gainMapLength: Int? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitude: Double? = null,
    val gpsUtcTime: String? = null,
    val gpsProcessingMethod: String? = null,
    val cameraHints: String? = null
) {
    val hasCameraSection: Boolean
        get() = listOf(
            camera, software, iso, shutter, aperture, focalLength,
            exposureBias, flash, whiteBalance, meteringMode, digitalZoom, cameraHints
        ).any { !it.isNullOrBlank() }

    val hasColorHdrSection: Boolean
        get() = !colorProfile.isNullOrBlank() || isUltraHdr

    val hasLocationSection: Boolean
        get() = (latitude != null && longitude != null) ||
            altitude != null ||
            !gpsUtcTime.isNullOrBlank() ||
            !gpsProcessingMethod.isNullOrBlank()
}

object ExifMetadataExtractor {

    private val json = Json { ignoreUnknownKeys = true }

    fun extractFromLocal(context: Context, uri: Uri?, file: File?): RichPhotoMetadata {
        val exif: ExifInterface? = try {
            if (uri != null) {
                MediaLocationUtils.openOriginalInputStream(context, uri)?.use { ExifInterface(it) }
                    ?: file?.takeIf { it.exists() }?.let { ExifInterface(it.absolutePath) }
            } else {
                file?.takeIf { it.exists() }?.let { ExifInterface(it.absolutePath) }
            }
        } catch (_: Exception) {
            null
        }

        val jpegHeaders: JpegExtendedHeaders = try {
            val stream: InputStream? = if (uri != null) {
                MediaLocationUtils.openOriginalInputStream(context, uri)
                    ?: file?.takeIf { it.exists() }?.inputStream()
            } else {
                file?.takeIf { it.exists() }?.inputStream()
            }
            stream?.use { scanJpegExtendedHeaders(it) } ?: JpegExtendedHeaders()
        } catch (_: Exception) {
            JpegExtendedHeaders()
        }

        if (exif == null) {
            return RichPhotoMetadata(
                colorProfile = jpegHeaders.colorProfile,
                isUltraHdr = jpegHeaders.isUltraHdr,
                gainMapLength = jpegHeaders.gainMapLength
            )
        }

        val latLong = FloatArray(2)
        val hasLatLong = exif.getLatLong(latLong)
        val altitudeMeters = exif.getAltitude(Double.NaN).takeIf { !it.isNaN() }
            ?: MediaLocationUtils.parseAltitudeMeters(
                exif.getAttribute(ExifInterface.TAG_GPS_ALTITUDE),
                exif.getAttribute(ExifInterface.TAG_GPS_ALTITUDE_REF)
            )

        val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim()?.takeIf { it.isNotEmpty() }
        val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim()?.takeIf { it.isNotEmpty() }
        val cameraName = when {
            model != null && make != null && !model.startsWith(make, ignoreCase = true) -> "$make $model"
            model != null -> model
            else -> make
        }

        val width = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0).takeIf { it > 0 }
        val height = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0).takeIf { it > 0 }
        val megapixels = if (width != null && height != null) {
            ((width.toLong() * height.toLong()) / 100_000.0).roundToInt() / 10.0
        } else null

        val focal = MediaLocationUtils.parseRational(exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH))
        val focal35 = exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0).takeIf { it > 0 }
        val focalText = formatFocalLength(focal, focal35)

        val fNum = MediaLocationUtils.parseRational(exif.getAttribute(ExifInterface.TAG_F_NUMBER))
        val apertureText = fNum?.takeIf { it > 0.0 }?.let { String.format(Locale.US, "f/%.1f", it) }

        val expBias = MediaLocationUtils.parseRational(exif.getAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE))
        val expBiasText = expBias?.let {
            if (abs(it) < 0.01) "0 EV" else String.format(Locale.US, "%+.1f EV", it)
        }

        val zoom = MediaLocationUtils.parseRational(exif.getAttribute(ExifInterface.TAG_DIGITAL_ZOOM_RATIO))
        val zoomText = zoom?.takeIf { it > 1.01 }?.let { String.format(Locale.US, "%.1fx", it) }

        val tz = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)?.trim()?.takeIf { it.isNotEmpty() }
            ?: exif.getAttribute(ExifInterface.TAG_OFFSET_TIME)?.trim()?.takeIf { it.isNotEmpty() }
        val subSec = exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL)?.trim()?.takeIf { it.isNotEmpty() }
            ?: exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME)?.trim()?.takeIf { it.isNotEmpty() }

        val gpsDate = exif.getAttribute(ExifInterface.TAG_GPS_DATESTAMP)?.trim()?.replace(':', '-')
        val gpsTime = exif.getAttribute(ExifInterface.TAG_GPS_TIMESTAMP)?.trim()
        val gpsUtc = listOfNotNull(gpsDate?.takeIf { it.isNotEmpty() }, gpsTime?.takeIf { it.isNotEmpty() }?.let { "${it}Z" })
            .joinToString(" ")
            .takeIf { it.isNotBlank() }

        val gpsMethod = cleanAscii(exif.getAttribute(ExifInterface.TAG_GPS_PROCESSING_METHOD))
        val userComment = cleanAscii(exif.getAttribute(ExifInterface.TAG_USER_COMMENT))

        return RichPhotoMetadata(
            camera = cameraName,
            software = exif.getAttribute(ExifInterface.TAG_SOFTWARE)?.trim()?.takeIf { it.isNotEmpty() },
            iso = exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)?.trim()?.takeIf { it.isNotEmpty() },
            shutter = formatShutter(exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)),
            aperture = apertureText,
            focalLength = focalText,
            exposureBias = expBiasText,
            flash = formatFlash(exif.getAttributeInt(ExifInterface.TAG_FLASH, -1).takeIf { it >= 0 }),
            whiteBalance = formatWhiteBalance(exif.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, -1).takeIf { it >= 0 }),
            meteringMode = formatMeteringMode(exif.getAttributeInt(ExifInterface.TAG_METERING_MODE, -1).takeIf { it >= 0 }),
            digitalZoom = zoomText,
            width = width,
            height = height,
            megapixels = megapixels,
            capturedDateTime = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.trim()?.takeIf { it.isNotEmpty() },
            timezoneLabel = formatTimezoneLabel(tz, subSec),
            colorProfile = jpegHeaders.colorProfile,
            isUltraHdr = jpegHeaders.isUltraHdr,
            gainMapLength = jpegHeaders.gainMapLength,
            latitude = if (hasLatLong) latLong[0].toDouble() else null,
            longitude = if (hasLatLong) latLong[1].toDouble() else null,
            altitude = altitudeMeters,
            gpsUtcTime = gpsUtc,
            gpsProcessingMethod = gpsMethod,
            cameraHints = formatCameraHintsFromComment(userComment)
        )
    }

    fun extractFromRemoteJson(
        exifJson: String?,
        latitude: String? = null,
        longitude: String? = null,
        width: Int? = null,
        height: Int? = null
    ): RichPhotoMetadata {
        val lat = latitude?.toDoubleOrNull()
        val lng = longitude?.toDoubleOrNull()
        val mpFallback = if (width != null && height != null && width > 0 && height > 0) {
            ((width.toLong() * height.toLong()) / 100_000.0).roundToInt() / 10.0
        } else null

        if (exifJson.isNullOrBlank() || exifJson.trim() == "{}") {
            return RichPhotoMetadata(latitude = lat, longitude = lng, width = width, height = height, megapixels = mpFallback)
        }

        return try {
            val map = json.decodeFromString<Map<String, JsonElement>>(exifJson)
            fun str(key: String): String? {
                val el = map[key] ?: return null
                return when (el) {
                    is JsonPrimitive -> el.content.trim().takeIf { it.isNotEmpty() }
                    else -> null
                }
            }
            fun dbl(key: String): Double? = (map[key] as? JsonPrimitive)?.doubleOrNull ?: MediaLocationUtils.parseRational(str(key))
            fun intVal(key: String): Int? = (map[key] as? JsonPrimitive)?.intOrNull ?: str(key)?.toIntOrNull()
            fun boolVal(key: String): Boolean = (map[key] as? JsonPrimitive)?.booleanOrNull == true || str(key).equals("true", ignoreCase = true)

            val make = str("Make")
            val model = str("Model")
            val cameraName = when {
                model != null && make != null && !model.startsWith(make, ignoreCase = true) -> "$make $model"
                model != null -> model
                else -> make
            }

            val fNum = dbl("FNumber")
            val apertureText = fNum?.takeIf { it > 0.0 }?.let { String.format(Locale.US, "f/%.1f", it) }
                ?: str("ApertureFNumber")

            val focal = dbl("FocalLength")
            val focal35 = intVal("FocalLengthIn35mmFilm")?.takeIf { it > 0 }
            val focalText = formatFocalLength(focal, focal35)

            val expBias = dbl("ExposureBiasValue")
            val expBiasText = expBias?.let {
                if (abs(it) < 0.01) "0 EV" else String.format(Locale.US, "%+.1f EV", it)
            }

            val zoom = dbl("DigitalZoomRatio")
            val zoomText = zoom?.takeIf { it > 1.01 }?.let { String.format(Locale.US, "%.1fx", it) }

            val altitudeMeters = dbl("AltitudeMeters")
                ?: MediaLocationUtils.parseAltitudeMeters(str("GPSAltitude"), str("GPSAltitudeRef"))

            val tz = str("OffsetTimeOriginal") ?: str("OffsetTime") ?: str("OffsetTimeDigitized")
            val subSec = str("SubSecTimeOriginal") ?: str("SubSecTime")

            val hintsText = formatCameraHintsFromJson(map["CameraHints"] as? JsonObject)
                ?: formatCameraHintsFromComment(str("UserComment"))

            RichPhotoMetadata(
                camera = cameraName,
                software = str("Software"),
                iso = str("ISOSpeedRatings"),
                shutter = formatShutter(str("ExposureTime")),
                aperture = apertureText,
                focalLength = focalText,
                exposureBias = expBiasText,
                flash = formatFlash(intVal("Flash")),
                whiteBalance = formatWhiteBalance(intVal("WhiteBalance")),
                meteringMode = formatMeteringMode(intVal("MeteringMode")),
                digitalZoom = zoomText,
                width = width,
                height = height,
                megapixels = dbl("Megapixels") ?: mpFallback,
                capturedDateTime = str("DateTimeOriginal"),
                timezoneLabel = formatTimezoneLabel(tz, subSec),
                colorProfile = str("ColorProfile"),
                isUltraHdr = boolVal("UltraHDR"),
                gainMapLength = intVal("GainMapLength"),
                latitude = lat,
                longitude = lng,
                altitude = altitudeMeters,
                gpsUtcTime = str("GPSTimeUTC"),
                gpsProcessingMethod = cleanAscii(str("GPSProcessingMethod")),
                cameraHints = hintsText
            )
        } catch (_: Exception) {
            RichPhotoMetadata(latitude = lat, longitude = lng, width = width, height = height, megapixels = mpFallback)
        }
    }

    /**
     * Serializes extracted local metadata into a JSON string compatible with Room [CachedPhoto.exif_data]
     * and [extractFromRemoteJson].
     */
    fun toExifJson(meta: RichPhotoMetadata): String? {
        val obj = JSONObject()
        meta.camera?.let { obj.put("Model", it) }
        meta.software?.let { obj.put("Software", it) }
        meta.iso?.let { obj.put("ISOSpeedRatings", it) }
        meta.shutter?.let { obj.put("ExposureTime", it.removeSuffix("s").trim()) }
        meta.aperture?.let { obj.put("ApertureFNumber", it) }
        meta.megapixels?.let { obj.put("Megapixels", it) }
        meta.capturedDateTime?.let { obj.put("DateTimeOriginal", it) }
        meta.colorProfile?.let { obj.put("ColorProfile", it) }
        if (meta.isUltraHdr) obj.put("UltraHDR", true)
        meta.gainMapLength?.let { obj.put("GainMapLength", it) }
        meta.altitude?.let { obj.put("AltitudeMeters", it) }
        meta.gpsUtcTime?.let { obj.put("GPSTimeUTC", it) }
        meta.gpsProcessingMethod?.let { obj.put("GPSProcessingMethod", it) }
        return if (obj.length() > 0) obj.toString() else null
    }

    /**
     * Pure-Kotlin JPEG APP1 (XMP Ultra HDR GainMap) and APP2 (ICC_PROFILE) header scanner.
     * Stops at SOS (0xFFDA) or 1 MB so scanning stays sub-millisecond on large photos.
     */
    fun scanJpegExtendedHeaders(input: InputStream): JpegExtendedHeaders {
        val bis = BufferedInputStream(input, 32 * 1024)
        val soi0 = bis.read()
        val soi1 = bis.read()
        if (soi0 != 0xFF || soi1 != 0xD8) return JpegExtendedHeaders()

        val xmpBuilder = StringBuilder()
        val iccChunks = sortedMapOf<Int, ByteArray>()
        var bytesRead = 2
        val maxScan = 1_048_576

        while (bytesRead < maxScan) {
            val b = bis.read()
            if (b == -1) break
            bytesRead++
            if (b != 0xFF) continue

            var marker = bis.read()
            bytesRead++
            while (marker == 0xFF) {
                marker = bis.read()
                bytesRead++
            }
            if (marker == -1 || marker == 0xDA || marker == 0xD9) break
            if (marker == 0x01 || marker in 0xD0..0xD7) continue

            val lenHi = bis.read()
            val lenLo = bis.read()
            if (lenHi == -1 || lenLo == -1) break
            bytesRead += 2
            val segLen = ((lenHi shl 8) or lenLo) - 2
            if (segLen < 0) break

            if (marker == 0xE1 || marker == 0xE2) {
                val payload = readExact(bis, segLen)
                bytesRead += payload.size

                if (marker == 0xE1 && payload.size > 29) {
                    val header = String(payload, 0, 29, StandardCharsets.ISO_8859_1)
                    if (header == "http://ns.adobe.com/xap/1.0/\u0000") {
                        xmpBuilder.append(String(payload, 29, payload.size - 29, StandardCharsets.UTF_8))
                    }
                } else if (marker == 0xE2 && payload.size > 14) {
                    val header = String(payload, 0, 12, StandardCharsets.ISO_8859_1)
                    if (header == "ICC_PROFILE\u0000") {
                        val seqNo = payload[12].toInt() and 0xFF
                        iccChunks[seqNo] = payload.copyOfRange(14, payload.size)
                    }
                }
            } else {
                skipFully(bis, segLen.toLong())
                bytesRead += segLen
            }
        }

        var isUltraHdr = false
        var gainMapLength: Int? = null
        val xmp = xmpBuilder.toString()
        if (xmp.isNotEmpty()) {
            isUltraHdr = Regex("hdrgm:Version|Semantic=[\"']GainMap[\"']|<[^>]*Semantic>GainMap<", RegexOption.IGNORE_CASE)
                .containsMatchIn(xmp)
            if (isUltraHdr) {
                val lenMatch = Regex("Semantic=[\"']GainMap[\"'][^>]*Length=[\"'](\\d+)[\"']|Length=[\"'](\\d+)[\"'][^>]*Semantic=[\"']GainMap[\"']", RegexOption.IGNORE_CASE)
                    .find(xmp)
                gainMapLength = lenMatch?.let { m ->
                    (m.groupValues[1].ifEmpty { m.groupValues[2] }).toIntOrNull()
                }
            }
        }

        var colorProfile: String? = null
        if (iccChunks.isNotEmpty()) {
            val totalSize = iccChunks.values.sumOf { it.size }
            val merged = ByteArray(totalSize)
            var pos = 0
            for (chunk in iccChunks.values) {
                System.arraycopy(chunk, 0, merged, pos, chunk.size)
                pos += chunk.size
            }
            colorProfile = detectIccProfileName(merged)
        }

        return JpegExtendedHeaders(
            colorProfile = colorProfile,
            isUltraHdr = isUltraHdr,
            gainMapLength = gainMapLength
        )
    }

    private fun detectIccProfileName(iccData: ByteArray): String? {
        val sb = StringBuilder(iccData.size)
        for (b in iccData) {
            val ch = b.toInt() and 0xFF
            if (ch in 0x20..0x7E) sb.append(ch.toChar())
        }
        val ascii = sb.toString()
        val known = listOf("Display P3", "DCI-P3", "Adobe RGB", "ProPhoto RGB", "Rec. 2020", "BT.2020", "sRGB")
        return known.firstOrNull { ascii.contains(it, ignoreCase = true) }
    }

    private fun readExact(input: InputStream, length: Int): ByteArray {
        val out = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(out, offset, length - offset)
            if (read == -1) return out.copyOf(offset)
            offset += read
        }
        return out
    }

    private fun skipFully(input: InputStream, count: Long) {
        var remaining = count
        val buf = ByteArray(4096)
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else {
                val r = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (r == -1) break
                remaining -= r
            }
        }
    }

    fun formatShutter(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val seconds = MediaLocationUtils.parseRational(trimmed) ?: return "${trimmed}s"
        if (seconds <= 0.0) return null
        return if (seconds < 1.0) {
            val denom = (1.0 / seconds).roundToInt().coerceAtLeast(1)
            "1/${denom}s"
        } else {
            val formatted = if (abs(seconds - seconds.roundToInt()) < 0.05) {
                seconds.roundToInt().toString()
            } else {
                String.format(Locale.US, "%.1f", seconds)
            }
            "${formatted}s"
        }
    }

    fun formatFocalLength(focalMm: Double?, focal35Mm: Int?): String? {
        if (focalMm == null || focalMm <= 0.0) return null
        val base = String.format(Locale.US, "%.1f mm", focalMm)
        return if (focal35Mm != null && focal35Mm > 0) "$base ($focal35Mm mm eq.)" else base
    }

    fun formatFlash(code: Int?): String? {
        if (code == null) return null
        return if ((code and 0x1) != 0) "Fired" else "Did not fire"
    }

    fun formatWhiteBalance(code: Int?): String? = when (code) {
        0 -> "Auto"
        1 -> "Manual"
        else -> null
    }

    fun formatMeteringMode(code: Int?): String? = when (code) {
        1 -> "Average"
        2 -> "Center-weighted"
        3 -> "Spot"
        4 -> "Multi-spot"
        5 -> "Multi-segment"
        6 -> "Partial"
        else -> null
    }

    fun formatTimezoneLabel(offsetTime: String?, subSec: String?): String? {
        val parts = mutableListOf<String>()
        offsetTime?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add("UTC$it") }
        subSec?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add(".${it}s") }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
    }

    fun formatCameraHintsFromComment(comment: String?): String? {
        if (comment.isNullOrBlank()) return null
        val parts = mutableListOf<String>()
        Regex("bokehtype:(\\d+)", RegexOption.IGNORE_CASE).find(comment)?.groupValues?.get(1)?.toIntOrNull()?.let {
            if (it > 0) parts.add("Portrait Bokeh")
        }
        Regex("humanIn:(\\d+)", RegexOption.IGNORE_CASE).find(comment)?.groupValues?.get(1)?.toIntOrNull()?.let {
            if (it > 0) parts.add("Human Detected")
        }
        Regex("illum:(\\d+)", RegexOption.IGNORE_CASE).find(comment)?.groupValues?.get(1)?.toIntOrNull()?.let {
            parts.add("Light Lvl $it")
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
    }

    private fun formatCameraHintsFromJson(obj: JsonObject?): String? {
        if (obj == null) return null
        val parts = mutableListOf<String>()
        if ((obj["bokeh"] as? JsonPrimitive)?.booleanOrNull == true) parts.add("Portrait Bokeh")
        if ((obj["human_detected"] as? JsonPrimitive)?.booleanOrNull == true) parts.add("Human Detected")
        (obj["illumination"] as? JsonPrimitive)?.intOrNull?.let { parts.add("Light Lvl $it") }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
    }

    private fun cleanAscii(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw
            .replace(Regex("^(ASCII|UNICODE|JIS)\\u0000+", RegexOption.IGNORE_CASE), "")
            .replace("\u0000", "")
            .replace(Regex("[^\\x20-\\x7E]"), "")
            .trim()
        return cleaned.takeIf { it.isNotEmpty() }
    }
}
