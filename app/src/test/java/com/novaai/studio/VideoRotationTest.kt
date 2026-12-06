package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VideoRotationTest {
    @Test fun acceptsSupportedQuarterTurns() {
        listOf(0f, 90f, 180f, 270f).forEach { assertEquals(it, VideoRotation(it).degrees) }
    }
    @Test fun rejectsUnsupportedAngles() {
        assertThrows(IllegalArgumentException::class.java) { VideoRotation(45f) }
        assertThrows(IllegalArgumentException::class.java) { VideoRotation(Float.NaN) }
        assertThrows(IllegalArgumentException::class.java) { VideoRotation(Float.POSITIVE_INFINITY) }
    }
}
