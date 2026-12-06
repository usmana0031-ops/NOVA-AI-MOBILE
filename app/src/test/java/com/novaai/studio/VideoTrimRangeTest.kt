package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VideoTrimRangeTest {
    @Test fun convertsSecondsToMilliseconds() {
        val range = VideoTrimRange.fromSeconds("2", "15")
        assertEquals(2000L, range.startMs)
        assertEquals(15000L, range.endMs)
    }

    @Test fun rejectsNegativeStart() {
        assertThrows(IllegalArgumentException::class.java) { VideoTrimRange(-1L, 1000L) }
    }

    @Test fun rejectsEndBeforeOrAtStart() {
        assertThrows(IllegalArgumentException::class.java) { VideoTrimRange(1000L, 1000L) }
        assertThrows(IllegalArgumentException::class.java) { VideoTrimRange(2000L, 1000L) }
    }

    @Test fun rejectsMalformedAndOverflowingSeconds() {
        assertThrows(IllegalArgumentException::class.java) { VideoTrimRange.fromSeconds("abc", "5") }
        assertThrows(IllegalArgumentException::class.java) { VideoTrimRange.fromSeconds("9223372036854775", "9223372036854776") }
    }

    @Test fun acceptsRangeWithinSourceDuration() {
        val range = VideoTrimRange(2_000L, 15_000L)
        assertEquals(range, range.requireWithinDuration(15_000L))
    }

    @Test fun rejectsRangeBeyondSourceDuration() {
        assertThrows(IllegalArgumentException::class.java) {
            VideoTrimRange(2_000L, 15_001L).requireWithinDuration(15_000L)
        }
    }

    @Test fun rejectsUnknownSourceDuration() {
        assertThrows(IllegalArgumentException::class.java) {
            VideoTrimRange(0L, 1_000L).requireWithinDuration(0L)
        }
    }

    @Test fun rejectsRangesBeyondTwentyFourHours() {
        assertThrows(IllegalArgumentException::class.java) { VideoTrimRange(0L, 86_400_001L) }
    }
}
