package com.niccher.chege_photos_app.utils

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI

data class QrPairingPayload(
    val serverUrl: String?,
    val token: String
)

sealed class QrParseResult {
    data class Valid(val payload: QrPairingPayload) : QrParseResult()
    data class Invalid(val message: String) : QrParseResult()
}

object QrPairingParser {
    private val TOKEN_REGEX = Regex("^[A-Z0-9]{8}$")
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(rawContent: String): QrParseResult {
        val trimmed = rawContent.trim()
        if (trimmed.isEmpty()) {
            return QrParseResult.Invalid("Scanned QR code was empty.")
        }

        var parsedUrl: String? = null
        var parsedToken: String? = null

        // 1. Primary format from WebApp: {"url":"http://192.168.100.80:11080","token":"A1B2C3D4"}
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            try {
                val obj = json.parseToJsonElement(trimmed).jsonObject
                parsedUrl = obj["url"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() }
                parsedToken = obj["token"]?.jsonPrimitive?.content?.trim()
            } catch (_: Exception) {
                return QrParseResult.Invalid("Malformed QR pairing payload. Generate a fresh QR code in WebApp settings.")
            }
        } else if (trimmed.contains("://")) {
            // 2. Optional URL query format: http://host:port/pair?token=A1B2C3D4
            try {
                val uri = URI(trimmed)
                if (!uri.scheme.isNullOrBlank() && !uri.host.isNullOrBlank()) {
                    parsedUrl = buildString {
                        append(uri.scheme).append("://").append(uri.host)
                        if (uri.port > 0) append(":").append(uri.port)
                    }
                }
                val query = uri.rawQuery.orEmpty()
                parsedToken = query.split("&")
                    .mapNotNull { part ->
                        val kv = part.split("=", limit = 2)
                        if (kv.size == 2 && kv[0] == "token") kv[1] else null
                    }
                    .firstOrNull()
            } catch (_: Exception) {
                return QrParseResult.Invalid("Unrecognized QR code URL format.")
            }
        } else {
            // 3. Legacy raw 8-character token without URL
            parsedToken = trimmed
        }

        val normalizedToken = parsedToken?.trim()?.uppercase().orEmpty()
        if (!TOKEN_REGEX.matches(normalizedToken)) {
            return QrParseResult.Invalid("Scanned QR code did not contain a valid 8-character pairing token.")
        }

        return QrParseResult.Valid(
            QrPairingPayload(
                serverUrl = parsedUrl,
                token = normalizedToken
            )
        )
    }

    fun isLoopbackUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return try {
            val host = URI(url.trim()).host?.lowercase() ?: return false
            host == "localhost" || host == "127.0.0.1" || host == "::1"
        } catch (_: Exception) {
            false
        }
    }
}
