package com.niccher.chege_photos_app

import com.niccher.chege_photos_app.utils.QrPairingParser
import com.niccher.chege_photos_app.utils.QrParseResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrPairingParserTest {

    @Test
    fun parsesJsonQrPayloadWithLanUrlAndToken() {
        val raw = """{"url":"http://192.168.100.80:11080","token":"a2b3c4d5"}"""
        val result = QrPairingParser.parse(raw)

        assertTrue(result is QrParseResult.Valid)
        val payload = (result as QrParseResult.Valid).payload
        assertEquals("http://192.168.100.80:11080", payload.serverUrl)
        assertEquals("A2B3C4D5", payload.token)
        assertFalse(QrPairingParser.isLoopbackUrl(payload.serverUrl))
    }

    @Test
    fun parsesUriQueryTokenFormat() {
        val raw = "https://photos.chegecache.co.ke/pair?token=XYZ23456"
        val result = QrPairingParser.parse(raw)

        assertTrue(result is QrParseResult.Valid)
        val payload = (result as QrParseResult.Valid).payload
        assertEquals("https://photos.chegecache.co.ke", payload.serverUrl)
        assertEquals("XYZ23456", payload.token)
    }

    @Test
    fun rejectsMalformedOrInvalidTokenQr() {
        assertTrue(QrPairingParser.parse("").let { it is QrParseResult.Invalid })
        assertTrue(QrPairingParser.parse("""{"url":"http://192.168.100.80:11080","token":"SHORT"}""").let { it is QrParseResult.Invalid })
        assertTrue(QrPairingParser.parse("not-a-valid-token").let { it is QrParseResult.Invalid })
    }

    @Test
    fun detectsLoopbackUrls() {
        assertTrue(QrPairingParser.isLoopbackUrl("http://localhost:11080"))
        assertTrue(QrPairingParser.isLoopbackUrl("http://127.0.0.1:11080"))
        assertFalse(QrPairingParser.isLoopbackUrl("http://192.168.100.80:11080"))
        assertFalse(QrPairingParser.isLoopbackUrl(null))
    }

    @Test
    fun parsesBareTokenWithoutUrl() {
        val result = QrPairingParser.parse("ABCD2345")
        assertTrue(result is QrParseResult.Valid)
        val payload = (result as QrParseResult.Valid).payload
        assertNull(payload.serverUrl)
        assertEquals("ABCD2345", payload.token)
    }
}
