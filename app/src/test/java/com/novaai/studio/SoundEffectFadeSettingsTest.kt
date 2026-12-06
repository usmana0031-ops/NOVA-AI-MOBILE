package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class SoundEffectFadeSettingsTest {
    @Test fun legacyProjectDefaultsToNoFade() {
        assertEquals(SoundEffectFadeSettings(), SoundEffectFadeSettings.fromRaw(0L, 0L, 4_000L))
    }

    @Test fun fadeValuesArePreservedWithinClipDuration() {
        assertEquals(
            SoundEffectFadeSettings(1_200L, 2_300L),
            SoundEffectFadeSettings.fromRaw(1_200L, 2_300L, 5_000L)
        )
    }

    @Test fun negativeFadeValuesAreClampedToZero() {
        assertEquals(
            SoundEffectFadeSettings(0L, 0L),
            SoundEffectFadeSettings.fromRaw(-500L, -1L, 5_000L)
        )
    }

    @Test fun fadesLongerThanClipAreClampedToClipDuration() {
        assertEquals(
            SoundEffectFadeSettings(2_000L, 2_000L),
            SoundEffectFadeSettings.fromRaw(9_000L, 60_000L, 2_000L)
        )
    }

    @Test fun zeroDurationCannotRetainFade() {
        assertEquals(
            SoundEffectFadeSettings(0L, 0L),
            SoundEffectFadeSettings.fromRaw(500L, 500L, 0L)
        )
    }
}
