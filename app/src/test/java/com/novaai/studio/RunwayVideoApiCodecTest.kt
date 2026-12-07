package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunwayVideoApiCodecTest {
    @Test fun buildsOfficialTextToVideoPayload() {
        val payload = RunwayVideoApiCodec.textToVideoPayload(
            VideoGenerationRequest(
                prompt = "A cinematic sunrise over a futuristic city",
                modelId = "gen4.5",
                durationSeconds = 5,
                aspectRatio = "16:9"
            )
        )
        assertEquals("gen4.5", payload.getString("model"))
        assertEquals("A cinematic sunrise over a futuristic city", payload.getString("promptText"))
        assertEquals("1280:720", payload.getString("ratio"))
        assertEquals(5, payload.getInt("duration"))
    }

    @Test fun mapsOnlyVerifiedLandscapeAndPortraitRatios() {
        assertEquals("1280:720", RunwayVideoApiCodec.textToVideoPayload(
            VideoGenerationRequest("prompt", "gen4.5", durationSeconds = 5, aspectRatio = "16:9")
        ).getString("ratio"))
        assertEquals("720:1280", RunwayVideoApiCodec.textToVideoPayload(
            VideoGenerationRequest("prompt", "gen4.5", durationSeconds = 5, aspectRatio = "9:16")
        ).getString("ratio"))
        assertTrue(runCatching {
            RunwayVideoApiCodec.textToVideoPayload(
                VideoGenerationRequest("prompt", "gen4.5", durationSeconds = 5, aspectRatio = "1:1")
            )
        }.isFailure)
    }

    @Test fun mapsPendingAndRunningTaskStates() {
        assertEquals(VideoProviderSnapshot.State.QUEUED,
            RunwayVideoApiCodec.snapshot("""{"id":"task-1","status":"PENDING"}""").state)
        assertEquals(VideoProviderSnapshot.State.QUEUED,
            RunwayVideoApiCodec.snapshot("""{"id":"task-1","status":"THROTTLED"}""").state)
        assertEquals(VideoProviderSnapshot.State.PROCESSING,
            RunwayVideoApiCodec.snapshot("""{"id":"task-1","status":"RUNNING"}""").state)
    }

    @Test fun mapsSucceededTaskOnlyWithHttpsOutput() {
        val snapshot = RunwayVideoApiCodec.snapshot(
            """{"id":"task-1","status":"SUCCEEDED","output":["https://cdn.example/video.mp4"]}"""
        )
        assertEquals(VideoProviderSnapshot.State.SUCCEEDED, snapshot.state)
        assertEquals(100, snapshot.progressPercent)
        assertEquals("https://cdn.example/video.mp4", snapshot.resultUrl)
        assertTrue(runCatching {
            RunwayVideoApiCodec.snapshot(
                """{"id":"task-1","status":"SUCCEEDED","output":["http://cdn.example/video.mp4"]}"""
            )
        }.isFailure)
    }

    @Test fun mapsFailedAndCancelledTaskStates() {
        val failed = RunwayVideoApiCodec.snapshot(
            """{"id":"task-1","status":"FAILED","failure":"Generation failed"}"""
        )
        assertEquals(VideoProviderSnapshot.State.FAILED, failed.state)
        assertEquals("Generation failed", failed.errorMessage)
        assertEquals(VideoProviderSnapshot.State.CANCELLED,
            RunwayVideoApiCodec.snapshot("""{"id":"task-1","status":"CANCELED"}""").state)
        assertEquals(VideoProviderSnapshot.State.CANCELLING,
            RunwayVideoApiCodec.snapshot("""{"id":"task-1","status":"CANCELLING"}""").state)
    }

    @Test fun rejectsMissingTaskIdAndUnknownStatus() {
        assertTrue(runCatching {
            RunwayVideoApiCodec.snapshot("""{"status":"PENDING"}""")
        }.isFailure)
        assertTrue(runCatching {
            RunwayVideoApiCodec.snapshot("""{"id":"task-1","status":"MYSTERY"}""")
        }.isFailure)
    }

    @Test fun rejectsUnsupportedPromptAndModel() {
        assertTrue(runCatching {
            RunwayVideoApiCodec.textToVideoPayload(VideoGenerationRequest("x".repeat(1001), "gen4.5", durationSeconds = 5))
        }.isFailure)
        assertTrue(runCatching {
            RunwayVideoApiCodec.textToVideoPayload(VideoGenerationRequest("prompt", "made-up-model", durationSeconds = 5))
        }.isFailure)
    }
}
