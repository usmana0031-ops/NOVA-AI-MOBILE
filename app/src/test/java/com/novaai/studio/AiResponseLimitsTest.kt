package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.StringReader

class AiResponseLimitsTest {
    @Test fun readsResponseWithinLimit() {
        assertEquals("NOVA response", readBoundedText(StringReader("NOVA response"), 20))
    }

    @Test fun acceptsResponseExactlyAtLimit() {
        assertEquals("12345", readBoundedText(StringReader("12345"), 5))
    }

    @Test fun rejectsResponseOverLimit() {
        assertThrows(IllegalStateException::class.java) {
            readBoundedText(StringReader("123456"), 5)
        }
    }

    @Test fun rejectsInvalidLimit() {
        assertThrows(IllegalArgumentException::class.java) {
            readBoundedText(StringReader("x"), 0)
        }
    }
}
