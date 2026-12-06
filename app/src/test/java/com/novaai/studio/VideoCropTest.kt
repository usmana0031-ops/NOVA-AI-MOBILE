package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VideoCropTest {
    @Test fun zeroInsetKeepsFullFrame() {
        val crop = VideoCrop(0)
        assertEquals(-1f, crop.left, 0.0001f)
        assertEquals(1f, crop.right, 0.0001f)
        assertEquals(-1f, crop.bottom, 0.0001f)
        assertEquals(1f, crop.top, 0.0001f)
    }

    @Test fun appliesSymmetricCenterCrop() {
        val crop = VideoCrop(25)
        assertEquals(-0.5f, crop.left, 0.0001f)
        assertEquals(0.5f, crop.right, 0.0001f)
        assertEquals(-0.5f, crop.bottom, 0.0001f)
        assertEquals(0.5f, crop.top, 0.0001f)
    }

    @Test fun rejectsUnsafeCropInsets() {
        assertThrows(IllegalArgumentException::class.java) { VideoCrop(-1) }
        assertThrows(IllegalArgumentException::class.java) { VideoCrop(41) }
    }
}
