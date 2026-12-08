package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class VideoClipSplitTest {
    @Test fun splitsFiveSecondClipIntoTwoAndThreeSecondRanges() {
        val (first, second) = VideoClipSplit.split(8_000L, 5)
        assertEquals(VideoClipSegment(0L, 2_000L, 2), first)
        assertEquals(VideoClipSegment(2_000L, 5_000L, 3), second)
    }

    @Test fun respectsExistingTrimmedClipRangeWhenSplittingAgain() {
        val (first, second) = VideoClipSplit.split(12_000L, 8, 3_000L, 9_000L)
        assertEquals(VideoClipSegment(3_000L, 6_000L, 3), first)
        assertEquals(VideoClipSegment(6_000L, 9_000L, 3), second)
    }

    @Test fun clipsRequestedRangeToActualSourceDuration() {
        val (first, second) = VideoClipSplit.split(4_500L, 8)
        assertEquals(2_000L, first.endMs)
        assertEquals(4_500L, second.endMs)
        assertEquals(3, second.durationSeconds)
    }

    @Test fun rejectsRangesTooShortToCreateTwoValidParts() {
        assertThrows(IllegalArgumentException::class.java) { VideoClipSplit.split(3_999L, 8) }
        assertThrows(IllegalArgumentException::class.java) { VideoClipSplit.split(20_000L, 3) }
    }

    @Test fun dialogueSplitPreservesEveryWord() {
        val original = "A hero enters the city and finds a hidden door"
        val (first, second) = VideoClipSplit.splitDialogue(original)
        assertEquals(original, listOf(first, second).filter { it.isNotBlank() }.joinToString(" "))
        assertTrue(first.isNotBlank())
        assertTrue(second.isNotBlank())
    }

    @Test fun dialogueWithoutWhitespaceStaysInFirstPart() {
        assertEquals("Hello", VideoClipSplit.splitDialogue("Hello").first)
        assertEquals("", VideoClipSplit.splitDialogue("Hello").second)
    }
}
