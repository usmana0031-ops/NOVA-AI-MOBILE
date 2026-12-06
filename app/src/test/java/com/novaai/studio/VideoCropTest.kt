package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VideoCropTest {
    @Test fun zeroInsetsKeepFullFrame() {
        val crop = VideoCrop(0, 0, 0, 0)
        assertEquals(-1f, crop.left, 0.0001f)
        assertEquals(1f, crop.right, 0.0001f)
        assertEquals(-1f, crop.bottom, 0.0001f)
        assertEquals(1f, crop.top, 0.0001f)
    }

    @Test fun symmetricInsetsProduceCenterCrop() {
        val crop = VideoCrop(25, 25, 25, 25)
        assertEquals(-0.5f, crop.left, 0.0001f)
        assertEquals(0.5f, crop.right, 0.0001f)
        assertEquals(-0.5f, crop.bottom, 0.0001f)
        assertEquals(0.5f, crop.top, 0.0001f)
    }

    @Test fun independentInsetsAllowOffCenterCrop() {
        val crop = VideoCrop(10, 30, 20, 5)
        assertEquals(-0.8f, crop.left, 0.0001f)
        assertEquals(0.4f, crop.right, 0.0001f)
        assertEquals(0.6f, crop.top, 0.0001f)
        assertEquals(-0.9f, crop.bottom, 0.0001f)
    }

    @Test fun rejectsInvalidEdgesAndCollapsedFrame() {
        assertThrows(IllegalArgumentException::class.java) { VideoCrop(-1, 0, 0, 0) }
        assertThrows(IllegalArgumentException::class.java) { VideoCrop(41, 0, 0, 0) }
        assertThrows(IllegalArgumentException::class.java) { VideoCrop(40, 41, 0, 0) }
        assertThrows(IllegalArgumentException::class.java) { VideoCrop(0, 0, 40, 41) }
    }
}
