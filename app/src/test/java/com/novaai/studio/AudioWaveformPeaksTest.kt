package com.novaai.studio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AudioWaveformPeaksTest {
    @Test fun downsampleKeepsPeakFromEachBucket() {
        val result = downsampleWaveformPeaks(floatArrayOf(0.1f, -0.8f, 0.2f, 0.4f, -0.6f, 0.1f), 3)
        assertArrayEquals(floatArrayOf(0.8f, 0.4f, 0.6f), result, 0.0001f)
    }

    @Test fun downsamplePadsWhenThereAreFewerSamplesThanBars() {
        assertArrayEquals(floatArrayOf(0.5f, 0f, 0f, 0f), downsampleWaveformPeaks(floatArrayOf(-0.5f), 4), 0.0001f)
    }

    @Test fun downsampleReturnsSilenceForEmptySamples() {
        assertArrayEquals(FloatArray(4), downsampleWaveformPeaks(floatArrayOf(), 4), 0f)
    }

    @Test fun downsampleClampsInvalidAmplitude() {
        assertArrayEquals(floatArrayOf(1f, 1f), downsampleWaveformPeaks(floatArrayOf(2f, -3f), 2), 0f)
    }

    @Test fun targetBarsMustBePositive() {
        assertThrows(IllegalArgumentException::class.java) { downsampleWaveformPeaks(floatArrayOf(1f), 0) }
    }
}
