package com.novaai.studio

/**
 * Contract for a real remote text/image-to-video provider.
 *
 * Implementations must perform network I/O and return provider-confirmed state.
 * This interface deliberately contains no fake generation implementation.
 */
internal interface VideoGenerationProvider {
    val providerId: String

    suspend fun submit(request: VideoGenerationRequest): VideoProviderSnapshot
    suspend fun refresh(remoteJobId: String): VideoProviderSnapshot
    suspend fun cancel(remoteJobId: String): VideoProviderSnapshot
    suspend fun download(resultUrl: String): ByteArray
    suspend fun downloadTo(resultUrl: String, destination: java.io.OutputStream): Long
}

internal data class VideoGenerationRequest(
    val prompt: String,
    val modelId: String,
    val referenceImageUrls: List<String> = emptyList(),
    val durationSeconds: Int = 5,
    val aspectRatio: String = "16:9"
) {
    init {
        require(prompt.isNotBlank() && prompt.length <= 12_000) { "Video prompt must contain 1–12,000 characters." }
        require(modelId.isNotBlank()) { "A provider model must be selected." }
        require(referenceImageUrls.size <= 8) { "A maximum of eight reference images is supported." }
        require(referenceImageUrls.all { it.startsWith("https://") }) { "Reference images must use HTTPS URLs." }
        require(durationSeconds in 1..30) { "Video duration must be between 1 and 30 seconds." }
        require(aspectRatio in setOf("16:9", "9:16", "1:1")) { "Unsupported video aspect ratio." }
    }
}

internal data class VideoProviderSnapshot(
    val remoteJobId: String,
    val state: State,
    val progressPercent: Int = 0,
    val resultUrl: String? = null,
    val errorMessage: String? = null
) {
    enum class State { QUEUED, PROCESSING, SUCCEEDED, FAILED, CANCELLING, CANCELLED }

    init {
        require(remoteJobId.isNotBlank()) { "Provider job id is required." }
        require(progressPercent in 0..100) { "Provider progress must be between 0 and 100." }
        require(resultUrl == null || resultUrl.startsWith("https://")) { "Provider result URL must use HTTPS." }
        require(state != State.SUCCEEDED || !resultUrl.isNullOrBlank()) { "Successful provider jobs require a result URL." }
        require(state != State.FAILED || !errorMessage.isNullOrBlank()) { "Failed provider jobs require an error message." }
    }
}

/**
 * Maps only provider-confirmed snapshots into the local lifecycle model.
 * API keys/consent remain the caller's responsibility and must never be logged.
 */
internal object VideoGenerationProviderMapper {
    fun submitted(job: VideoGenerationJob, snapshot: VideoProviderSnapshot): VideoGenerationJob {
        require(job.status == VideoGenerationStatus.SUBMITTING) { "Job must be submitting." }
        return job.markSubmitted(snapshot.remoteJobId).applySnapshot(snapshot)
    }

    fun refresh(job: VideoGenerationJob, snapshot: VideoProviderSnapshot): VideoGenerationJob {
        require(job.remoteJobId == snapshot.remoteJobId) { "Provider job id does not match this local job." }
        require(job.status in setOf(VideoGenerationStatus.SUBMITTED, VideoGenerationStatus.PROCESSING,
            VideoGenerationStatus.CANCELLING)) { "Local job is not active." }
        return job.applySnapshot(snapshot)
    }

    private fun VideoGenerationJob.applySnapshot(snapshot: VideoProviderSnapshot): VideoGenerationJob =
        when (snapshot.state) {
            VideoProviderSnapshot.State.QUEUED ->
                if (progressPercent == 0) copy(status = VideoGenerationStatus.SUBMITTED)
                else updateProgress(progressPercent)
            VideoProviderSnapshot.State.PROCESSING -> updateProgress(snapshot.progressPercent.coerceAtMost(99))
            VideoProviderSnapshot.State.SUCCEEDED -> complete(requireNotNull(snapshot.resultUrl))
            VideoProviderSnapshot.State.FAILED -> fail(requireNotNull(snapshot.errorMessage))
            VideoProviderSnapshot.State.CANCELLING ->
                if (status == VideoGenerationStatus.CANCELLING) this else requestCancellation()
            VideoProviderSnapshot.State.CANCELLED ->
                if (status == VideoGenerationStatus.CANCELLING) markCancelled()
                else throw IllegalStateException("Provider cancelled a job that was not locally cancelling.")
        }
}
