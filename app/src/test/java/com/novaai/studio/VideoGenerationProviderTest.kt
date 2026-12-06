package com.novaai.studio

import org.junit.Assert.*
import org.junit.Test

class VideoGenerationProviderTest {
    private fun queued() = VideoGenerationJob(
        id = "local-1",
        prompt = "A cinematic sunrise over a futuristic city",
        providerId = "provider-a",
        modelId = "video-model"
    )

    @Test fun validatesGenerationRequestBeforeProviderCall() {
        assertTrue(runCatching { VideoGenerationRequest("", "model") }.isFailure)
        assertTrue(runCatching { VideoGenerationRequest("prompt", "") }.isFailure)
        assertTrue(runCatching { VideoGenerationRequest("prompt", "model", durationSeconds = 31) }.isFailure)
        assertTrue(runCatching { VideoGenerationRequest("prompt", "model", referenceImageUrls = listOf("http://unsafe")) }.isFailure)
        assertEquals(5, VideoGenerationRequest("prompt", "model").durationSeconds)
    }

    @Test fun mapsProviderSubmissionAndProgressToLocalJob() {
        val submitting = queued().beginSubmission()
        val submitted = VideoGenerationProviderMapper.submitted(
            submitting,
            VideoProviderSnapshot("remote-1", VideoProviderSnapshot.State.QUEUED)
        )
        assertEquals(VideoGenerationStatus.SUBMITTED, submitted.status)

        val processing = VideoGenerationProviderMapper.refresh(
            submitted,
            VideoProviderSnapshot("remote-1", VideoProviderSnapshot.State.PROCESSING, 42)
        )
        assertEquals(VideoGenerationStatus.PROCESSING, processing.status)
        assertEquals(42, processing.progressPercent)
    }

    @Test fun mapsProviderSuccessOnlyWithSecureResultUrl() {
        val submitted = VideoGenerationProviderMapper.submitted(
            queued().beginSubmission(),
            VideoProviderSnapshot("remote-1", VideoProviderSnapshot.State.QUEUED)
        )
        val completed = VideoGenerationProviderMapper.refresh(
            submitted,
            VideoProviderSnapshot("remote-1", VideoProviderSnapshot.State.SUCCEEDED, 100, "https://cdn.example/video.mp4")
        )
        assertEquals(VideoGenerationStatus.SUCCEEDED, completed.status)
        assertEquals(100, completed.progressPercent)
        assertEquals("https://cdn.example/video.mp4", completed.resultUrl)
    }

    @Test fun rejectsSnapshotsForDifferentRemoteJobs() {
        val submitted = VideoGenerationProviderMapper.submitted(
            queued().beginSubmission(),
            VideoProviderSnapshot("remote-1", VideoProviderSnapshot.State.QUEUED)
        )
        assertTrue(runCatching {
            VideoGenerationProviderMapper.refresh(
                submitted,
                VideoProviderSnapshot("remote-2", VideoProviderSnapshot.State.PROCESSING, 20)
            )
        }.isFailure)
    }

    @Test fun mapsCancellationAndRepeatedCancellationSnapshots() {
        val submitted = VideoGenerationProviderMapper.submitted(
            queued().beginSubmission(),
            VideoProviderSnapshot("remote-1", VideoProviderSnapshot.State.QUEUED)
        )
        val cancelling = VideoGenerationProviderMapper.refresh(
            submitted,
            VideoProviderSnapshot("remote-1", VideoProviderSnapshot.State.CANCELLING)
        )
        assertEquals(VideoGenerationStatus.CANCELLING, cancelling.status)
        val stillCancelling = VideoGenerationProviderMapper.refresh(
            cancelling,
            VideoProviderSnapshot("remote-1", VideoProviderSnapshot.State.CANCELLING)
        )
        assertEquals(VideoGenerationStatus.CANCELLING, stillCancelling.status)
        val cancelled = VideoGenerationProviderMapper.refresh(
            stillCancelling,
            VideoProviderSnapshot("remote-1", VideoProviderSnapshot.State.CANCELLED)
        )
        assertEquals(VideoGenerationStatus.CANCELLED, cancelled.status)
    }

    @Test fun requiresMatchingProviderJobAndErrorForFailure() {
        assertTrue(runCatching {
            VideoProviderSnapshot("remote-1", VideoProviderSnapshot.State.FAILED)
        }.isFailure)
        val submitted = VideoGenerationProviderMapper.submitted(
            queued().beginSubmission(),
            VideoProviderSnapshot("remote-1", VideoProviderSnapshot.State.QUEUED)
        )
        val failed = VideoGenerationProviderMapper.refresh(
            submitted,
            VideoProviderSnapshot("remote-1", VideoProviderSnapshot.State.FAILED, errorMessage = "Provider rejected request")
        )
        assertEquals(VideoGenerationStatus.FAILED, failed.status)
        assertEquals("Provider rejected request", failed.errorMessage)
    }
}
