package com.novaai.studio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ImageEditMultipartTest {
    @Test fun includesModelPromptAndImageParts() {
        val body = ImageEditMultipart.build("NOVA_TEST_boundary", "gpt-image-2.5-sunburst", "Keep the same character", "1024x1024", byteArrayOf(1, 2, 3), "image/png", "hero.png").toString(Charsets.ISO_8859_1)
        assertTrue(body.contains("name=\"model\""))
        assertTrue(body.contains("gpt-image-2.5-sunburst"))
        assertTrue(body.contains("name=\"prompt\""))
        assertTrue(body.contains("Keep the same character"))
        assertTrue(body.contains("name=\"image[]\"; filename=\"hero.png\""))
        assertTrue(body.contains("Content-Type: image/png"))
        assertTrue(body.endsWith("--NOVA_TEST_boundary--\r\n"))
    }

    @Test fun sanitizesFilename() {
        val body = ImageEditMultipart.build("NOVA_TEST_boundary", "model", "prompt", "1024x1024", byteArrayOf(1), "image/jpeg", "../../hero image.jpg").toString(Charsets.ISO_8859_1)
        assertFalse(body.contains("../../"))
        assertTrue(body.contains("filename=\"....heroimage.jpg\""))
    }

    @Test fun rejectsUnsupportedMimeTypes() {
        assertThrows(IllegalArgumentException::class.java) {
            ImageEditMultipart.build("NOVA_TEST_boundary", "model", "prompt", "1024x1024", byteArrayOf(1), "image/gif", "x.gif")
        }
    }

    @Test fun rejectsOversizedReferenceImages() {
        assertThrows(IllegalArgumentException::class.java) {
            ImageEditMultipart.build("NOVA_TEST_boundary", "model", "prompt", "1024x1024", ByteArray(ImageEditMultipart.MAX_IMAGE_BYTES + 1), "image/png", "x.png")
        }
    }

    @Test fun rejectsInvalidBoundaryAndBlankPrompt() {
        assertThrows(IllegalArgumentException::class.java) {
            ImageEditMultipart.build("bad", "model", "prompt", "1024x1024", byteArrayOf(1), "image/png", "x.png")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ImageEditMultipart.build("NOVA_TEST_boundary", "model", " ", "1024x1024", byteArrayOf(1), "image/png", "x.png")
        }
    }
}
