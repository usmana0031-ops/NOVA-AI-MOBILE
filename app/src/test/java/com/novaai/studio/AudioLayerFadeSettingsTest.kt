package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioLayerFadeSettingsTest {
    @Test fun oldProjectsDefaultToNoFades() {
        assertEquals(AudioLayerFadeSettings(), AudioLayerFadeSettings.fromRaw(0L, 0L, 4_000L))
    }

    @Test fun clampsFadesToTrimmedPlaybackDuration() {
        assertEquals(
            AudioLayerFadeSettings(2_000L, 2_000L),
            AudioLayerFadeSettings.fromRaw(8_000L, 9_000L, 2_000L)
        )
    }

    @Test fun computesTimelineDurationAfterSpeedChange() {
        assertEquals(2_500L, AudioLayerFadeSettings.timelineDurationMs(1_000L, 6_000L, 2f))
    }

    @Test fun roundsFractionalPlaybackDurationUp() {
        assertEquals(1_251L, AudioLayerFadeSettings.timelineDurationMs(0L, 1_000L, 0.8f))
    }

    @Test fun zeroDurationClampsBothFadesToZero() {
        assertEquals(AudioLayerFadeSettings(), AudioLayerFadeSettings.fromRaw(500L, 500L, 0L))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidSourceRange() {
        AudioLayerFadeSettings.timelineDurationMs(500L, 500L, 1f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidPlaybackSpeed() {
        AudioLayerFadeSettings.timelineDurationMs(0L, 1_000L, 0f)
    }
}
