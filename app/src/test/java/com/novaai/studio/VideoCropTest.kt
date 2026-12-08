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

    @Test fun centeredAspectCropForPortraitOutputCropsLandscapeWidth() {
        val crop = VideoCrop.centeredForAspect(1920, 1080, 9f / 16f)
        assertEquals(crop.leftInsetPercent, crop.rightInsetPercent)
        assertEquals(0, crop.topInsetPercent)
        assertEquals(0, crop.bottomInsetPercent)
        assertEquals(34, crop.leftInsetPercent)
    }

    @Test fun centeredAspectCropForLandscapeOutputCropsPortraitHeight() {
        val crop = VideoCrop.centeredForAspect(1080, 1920, 16f / 9f)
        assertEquals(0, crop.leftInsetPercent)
        assertEquals(0, crop.rightInsetPercent)
        assertEquals(crop.topInsetPercent, crop.bottomInsetPercent)
        assertEquals(34, crop.topInsetPercent)
    }

    @Test fun squareAspectCropKeepsSquareSourceUnchanged() {
        assertEquals(VideoCrop(0, 0, 0, 0), VideoCrop.centeredForAspect(1080, 1080, 1f))
    }

    @Test fun rejectsInvalidAspectCropInputs() {
        assertThrows(IllegalArgumentException::class.java) { VideoCrop.centeredForAspect(0, 1080, 1f) }
        assertThrows(IllegalArgumentException::class.java) { VideoCrop.centeredForAspect(1080, 1080, Float.NaN) }
        assertThrows(IllegalArgumentException::class.java) { VideoCrop.centeredForAspect(1080, 1080, 0f) }
    }

    @Test fun rejectsInvalidEdgesAndCollapsedFrame() {
        assertThrows(IllegalArgumentException::class.java) { VideoCrop(-1, 0, 0, 0) }
        assertThrows(IllegalArgumentException::class.java) { VideoCrop(41, 0, 0, 0) }
        assertThrows(IllegalArgumentException::class.java) { VideoCrop(40, 41, 0, 0) }
        assertThrows(IllegalArgumentException::class.java) { VideoCrop(0, 0, 40, 41) }
    }
}
