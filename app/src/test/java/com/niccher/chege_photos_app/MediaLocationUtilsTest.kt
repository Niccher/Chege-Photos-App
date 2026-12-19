package com.niccher.chege_photos_app

import com.niccher.chege_photos_app.utils.MediaLocationUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaLocationUtilsTest {

    @Test
    fun parseRationalHandlesFractionsDecimalsAndInvalidInputs() {
        assertEquals(2505.0, MediaLocationUtils.parseRational("2505/1")!!, 0.0001)
        assertEquals(1.8, MediaLocationUtils.parseRational("18/10")!!, 0.0001)
        assertEquals(1578.5, MediaLocationUtils.parseRational("1578.5")!!, 0.0001)
        assertNull(MediaLocationUtils.parseRational("100/0"))
        assertNull(MediaLocationUtils.parseRational(""))
        assertNull(MediaLocationUtils.parseRational(null))
        assertNull(MediaLocationUtils.parseRational("invalid"))
    }

    @Test
    fun parseAltitudeMetersAppliesSeaLevelReference() {
        assertEquals(2505.0, MediaLocationUtils.parseAltitudeMeters("2505/1", "0")!!, 0.0001)
        assertEquals(2505.0, MediaLocationUtils.parseAltitudeMeters("2505/1", "\u0000")!!, 0.0001)
        assertEquals(1536.0, MediaLocationUtils.parseAltitudeMeters("1536/1", null)!!, 0.0001)
        assertEquals(-42.5, MediaLocationUtils.parseAltitudeMeters("85/2", "1")!!, 0.0001)
        assertEquals(-12.0, MediaLocationUtils.parseAltitudeMeters("12/1", "\u0001")!!, 0.0001)
        assertEquals(-86.0, MediaLocationUtils.parseAltitudeMeters("86", "Below Sea Level")!!, 0.0001)
        assertEquals(0.0, MediaLocationUtils.parseAltitudeMeters("0/1", "0")!!, 0.0001)
        assertNull(MediaLocationUtils.parseAltitudeMeters(null, "0"))
    }

    @Test
    fun formatAltitudeDisplaysWholeAndFractionalMeters() {
        assertEquals("2505 m above sea level", MediaLocationUtils.formatAltitude(2505.0))
        assertEquals("1536.4 m above sea level", MediaLocationUtils.formatAltitude(1536.42))
        assertEquals("42.5 m below sea level", MediaLocationUtils.formatAltitude(-42.5))
        assertEquals("12 m below sea level", MediaLocationUtils.formatAltitude(-12.0))
        assertEquals("0 m above sea level", MediaLocationUtils.formatAltitude(0.0))
    }
}
