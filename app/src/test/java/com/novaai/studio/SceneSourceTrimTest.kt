package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SceneSourceTrimTest {
    @Test fun trimsStartWithoutChangingSourceEnd() {
        val result = SceneSourceTrim.trimStart(SceneSourceRange(1_000L, 6_000L))
        assertEquals(SceneSourceRange(1_500L, 6_000L), result)
        assertEquals(4_500L, result.durationMs)
    }

    @Test fun trimsEndWithoutChangingSourceStart() {
        val result = SceneSourceTrim.trimEnd(SceneSourceRange(1_000L, 6_000L))
        assertEquals(SceneSourceRange(1_000L, 5_500L), result)
    }

    @Test fun rejectsTrimThatWouldLeaveLessThanOneSecond() {
        assertThrows(IllegalArgumentException::class.java) {
            SceneSourceTrim.trimStart(SceneSourceRange(0L, 1_400L), 500L)
        }
    }

    @Test fun rejectsZeroOrNegativeTrimAmount() {
        assertThrows(IllegalArgumentException::class.java) {
            SceneSourceTrim.trimEnd(SceneSourceRange(0L, 2_000L), 0L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SceneSourceTrim.trimStart(SceneSourceRange(0L, 2_000L), -1L)
        }
    }

    @Test fun rejectsInvalidSourceRanges() {
        assertThrows(IllegalArgumentException::class.java) { SceneSourceRange(-1L, 2_000L) }
        assertThrows(IllegalArgumentException::class.java) { SceneSourceRange(2_000L, 2_000L) }
    }
}
