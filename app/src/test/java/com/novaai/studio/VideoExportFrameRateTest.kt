package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoExportFrameRateTest {
    @Test fun supportedRatesAreExposedInAscendingOrder() {
        assertEquals(listOf(24, 30, 60), VideoExportFrameRate.SUPPORTED)
    }

    @Test fun supportedRatesRemainUnchanged() {
        listOf(24, 30, 60).forEach { assertEquals(it, VideoExportFrameRate.normalize(it)) }
    }

    @Test fun unsupportedPersistedRatesFallBackToStandardThirtyFps() {
        listOf(-1, 0, 25, 48, 120).forEach { assertEquals(30, VideoExportFrameRate.normalize(it)) }
    }
}
