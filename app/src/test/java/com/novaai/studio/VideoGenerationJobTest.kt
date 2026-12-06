package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoGenerationJobTest {
    private fun queued() = VideoGenerationJob(
        id = "local-1", prompt = "A cinematic sunrise", providerId = "provider-x", modelId = "video-model"
    )

    @Test fun followsSubmissionProgressAndCompletionLifecycle() {
        val submitting = queued().beginSubmission()
        assertEquals(1, submitting.attempt)
        val submitted = submitting.markSubmitted("remote-42")
        val processing = submitted.updateProgress(35).updateProgress(70)
        val done = processing.complete("https://cdn.example/video.mp4")
        assertEquals(VideoGenerationStatus.SUCCEEDED, done.status)
        assertEquals(100, done.progressPercent)
        assertEquals("remote-42", done.remoteJobId)
        assertEquals("https://cdn.example/video.mp4", done.resultUrl)
    }

    @Test fun failedJobCanRetryAndAttemptCountIncrements() {
        val failed = queued().beginSubmission().fail("Provider timeout")
        val retry = failed.beginSubmission()
        assertEquals(2, retry.attempt)
        assertEquals(VideoGenerationStatus.SUBMITTING, retry.status)
        assertNull(retry.errorMessage)
    }

    @Test fun cancellationRequiresRequestThenAcknowledgement() {
        val cancelling = queued().beginSubmission().markSubmitted("remote-9").requestCancellation()
        assertEquals(VideoGenerationStatus.CANCELLING, cancelling.status)
        assertEquals(VideoGenerationStatus.CANCELLED, cancelling.markCancelled().status)
    }

    @Test(expected = IllegalStateException::class)
    fun cannotCompleteQueuedJob() {
        queued().complete("https://cdn.example/video.mp4")
    }

    @Test(expected = IllegalArgumentException::class)
    fun progressCannotJumpToCompleteBeforeResultExists() {
        queued().beginSubmission().markSubmitted("remote-1").updateProgress(100)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInsecureResultUrl() {
        queued().beginSubmission().markSubmitted("remote-1").complete("http://cdn.example/video.mp4")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankRemoteId() {
        queued().beginSubmission().markSubmitted(" ")
    }

    @Test(expected = IllegalArgumentException::class)
    fun cannotMoveProgressBackwards() {
        queued().beginSubmission().markSubmitted("remote-1").updateProgress(60).updateProgress(40)
    }
}
