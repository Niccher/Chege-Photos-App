package com.niccher.chege_photos_app

import com.niccher.chege_photos_app.utils.ExifMetadataExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class ExifMetadataExtractorTest {

    @Test
    fun scansUltraHdrGainMapAndDisplayP3FromJpegHeaders() {
        val xmpXml = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description xmlns:hdrgm="http://ns.adobe.com/hdr-gain-map/1.0/" hdrgm:Version="1.0">
                  <Container:Item Item:Semantic="GainMap" Item:Mime="image/jpeg" Item:Length="608342"/>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
        val app1Payload = ("http://ns.adobe.com/xap/1.0/\u0000" + xmpXml).toByteArray(StandardCharsets.UTF_8)
        val iccPayload = ("ICC_PROFILE\u0000\u0001\u0001" + "Display P3").toByteArray(StandardCharsets.ISO_8859_1)

        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte())) // SOI
        // APP1
        out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte()))
        val app1Len = app1Payload.size + 2
        out.write((app1Len shr 8) and 0xFF)
        out.write(app1Len and 0xFF)
        out.write(app1Payload)
        // APP2
        out.write(byteArrayOf(0xFF.toByte(), 0xE2.toByte()))
        val app2Len = iccPayload.size + 2
        out.write((app2Len shr 8) and 0xFF)
        out.write(app2Len and 0xFF)
        out.write(iccPayload)
        // SOS + EOI
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x02, 0xFF.toByte(), 0xD9.toByte()))

        val headers = ExifMetadataExtractor.scanJpegExtendedHeaders(ByteArrayInputStream(out.toByteArray()))
        assertTrue(headers.isUltraHdr)
        assertEquals(608342, headers.gainMapLength)
        assertEquals("Display P3", headers.colorProfile)
    }

    @Test
    fun extractsRichRemoteExifJsonIncludingAltitudeTimezoneColorAndHints() {
        val sampleJson = """
            {
              "Make": "TECNO",
              "Model": "TECNO CM6",
              "Software": "MediaTek Camera Application",
              "ExposureTime": "1/2907",
              "FNumber": "18/10",
              "ISOSpeedRatings": 52,
              "FocalLength": "56/10",
              "FocalLengthIn35mmFilm": 23,
              "ExposureBiasValue": "-6/1",
              "Flash": 0,
              "WhiteBalance": 0,
              "MeteringMode": 2,
              "OffsetTimeOriginal": "+03:00",
              "SubSecTimeOriginal": "390",
              "GPSAltitude": "2505/1",
              "GPSAltitudeRef": "0",
              "AltitudeMeters": 2505.0,
              "GPSTimeUTC": "2026-12-16 10:07:59Z",
              "GPSProcessingMethod": "GPS",
              "ColorProfile": "Display P3",
              "UltraHDR": true,
              "GainMapLength": 608342,
              "Megapixels": 12.4,
              "CameraHints": {"bokeh": false, "human_detected": true, "illumination": 2}
            }
        """.trimIndent()

        val meta = ExifMetadataExtractor.extractFromRemoteJson(
            exifJson = sampleJson,
            latitude = "-0.6596",
            longitude = "36.5836",
            width = 3048,
            height = 4064
        )

        assertEquals("TECNO CM6", meta.camera)
        assertEquals("MediaTek Camera Application", meta.software)
        assertEquals("1/2907s", meta.shutter)
        assertEquals("f/1.8", meta.aperture)
        assertEquals("52", meta.iso)
        assertEquals("5.6 mm (23 mm eq.)", meta.focalLength)
        assertEquals("-6.0 EV", meta.exposureBias)
        assertEquals("Did not fire", meta.flash)
        assertEquals("Auto", meta.whiteBalance)
        assertEquals("Center-weighted", meta.meteringMode)
        assertEquals("UTC+03:00 • .390s", meta.timezoneLabel)
        assertEquals("Display P3", meta.colorProfile)
        assertTrue(meta.isUltraHdr)
        assertEquals(608342, meta.gainMapLength)
        assertEquals(2505.0, meta.altitude!!, 0.01)
        assertEquals("GPS", meta.gpsProcessingMethod)
        assertEquals("2026-12-16 10:07:59Z", meta.gpsUtcTime)
        assertEquals("Human Detected • Light Lvl 2", meta.cameraHints)
        assertTrue(meta.hasColorHdrSection)
        assertTrue(meta.hasCameraSection)
        assertTrue(meta.hasLocationSection)
    }

    @Test
    fun parsesMediaTekUserCommentHintsCleanly() {
        val comment = "0-3048x4064-1-0-{}-0-24#bokehtype:1#;ts:788838;illum:2 scene:0 humanIn:1;"
        assertEquals(
            "Portrait Bokeh • Human Detected • Light Lvl 2",
            ExifMetadataExtractor.formatCameraHintsFromComment(comment)
        )
        assertFalse(ExifMetadataExtractor.scanJpegExtendedHeaders(ByteArrayInputStream(byteArrayOf(0, 1, 2))).isUltraHdr)
    }
}
