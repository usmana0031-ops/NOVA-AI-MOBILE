package com.novaai.studio

/**
 * Provider-neutral lifecycle for a single remote video-generation request.
 *
 * This is deliberately only the local job contract/state machine. It does not
 * submit requests or pretend a provider exists; a provider adapter must perform
 * submission, polling, download and cancellation before the UI can mark a job done.
 */
internal enum class VideoGenerationStatus {
    QUEUED, SUBMITTING, SUBMITTED, PROCESSING, SUCCEEDED, FAILED, CANCELLING, CANCELLED
}

internal data class VideoGenerationJob(
    val id: String,
    val prompt: String,
    val providerId: String,
    val modelId: String,
    val status: VideoGenerationStatus = VideoGenerationStatus.QUEUED,
    val remoteJobId: String? = null,
    val progressPercent: Int = 0,
    val resultUrl: String? = null,
    val errorMessage: String? = null,
    val attempt: Int = 0
) {
    init {
        require(id.isNotBlank()) { "Job id is required." }
        require(prompt.isNotBlank()) { "A video prompt is required." }
        require(providerId.isNotBlank()) { "Provider id is required." }
        require(modelId.isNotBlank()) { "Model id is required." }
        require(progressPercent in 0..100) { "Progress must be between 0 and 100." }
        require(attempt >= 0) { "Attempt cannot be negative." }
        require(resultUrl == null || resultUrl.startsWith("https://")) {
            "Generated video result must use HTTPS."
        }
        require(status != VideoGenerationStatus.SUCCEEDED || !resultUrl.isNullOrBlank()) {
            "A successful generation must include a result URL."
        }
        require(status !in setOf(VideoGenerationStatus.SUBMITTED, VideoGenerationStatus.PROCESSING,
            VideoGenerationStatus.CANCELLING) || !remoteJobId.isNullOrBlank()) {
            "This status requires a remote provider job id."
        }
        require(status != VideoGenerationStatus.FAILED || !errorMessage.isNullOrBlank()) {
            "A failed generation must include an error message."
        }
    }

    fun beginSubmission(): VideoGenerationJob {
        check(status == VideoGenerationStatus.QUEUED || status == VideoGenerationStatus.FAILED) {
            "Only queued or failed jobs can be submitted."
        }
        return copy(status = VideoGenerationStatus.SUBMITTING, remoteJobId = null,
            progressPercent = 0, resultUrl = null, errorMessage = null, attempt = attempt + 1)
    }

    fun markSubmitted(remoteId: String): VideoGenerationJob {
        check(status == VideoGenerationStatus.SUBMITTING) { "Job is not being submitted." }
        require(remoteId.isNotBlank()) { "Provider job id is required." }
        return copy(status = VideoGenerationStatus.SUBMITTED, remoteJobId = remoteId)
    }

    fun updateProgress(percent: Int): VideoGenerationJob {
        check(status == VideoGenerationStatus.SUBMITTED || status == VideoGenerationStatus.PROCESSING) {
            "Progress can only change for an active remote job."
        }
        require(percent in progressPercent..99) { "Progress must increase monotonically and stay below 100 until completion." }
        return copy(status = VideoGenerationStatus.PROCESSING, progressPercent = percent)
    }

    fun complete(url: String): VideoGenerationJob {
        check(status == VideoGenerationStatus.SUBMITTED || status == VideoGenerationStatus.PROCESSING) {
            "Only an active remote job can complete."
        }
        require(url.startsWith("https://")) { "Generated video result must use HTTPS." }
        return copy(status = VideoGenerationStatus.SUCCEEDED, progressPercent = 100, resultUrl = url,
            errorMessage = null)
    }

    fun fail(message: String): VideoGenerationJob {
        check(status in setOf(VideoGenerationStatus.SUBMITTING, VideoGenerationStatus.SUBMITTED,
            VideoGenerationStatus.PROCESSING, VideoGenerationStatus.CANCELLING)) {
            "This job cannot fail from its current state."
        }
        require(message.isNotBlank()) { "Failure reason is required." }
        return copy(status = VideoGenerationStatus.FAILED, errorMessage = message,
            resultUrl = null)
    }

    fun requestCancellation(): VideoGenerationJob {
        check(status in setOf(VideoGenerationStatus.SUBMITTED, VideoGenerationStatus.PROCESSING)) {
            "Only an active remote job can be cancelled."
        }
        return copy(status = VideoGenerationStatus.CANCELLING)
    }

    fun markCancelled(): VideoGenerationJob {
        check(status == VideoGenerationStatus.CANCELLING) { "Cancellation was not requested." }
        return copy(status = VideoGenerationStatus.CANCELLED)
    }
}
