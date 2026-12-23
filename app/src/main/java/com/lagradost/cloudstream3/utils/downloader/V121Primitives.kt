package com.lagradost.cloudstream3.utils.downloader

import kotlin.math.floor

/** A cumulative byte sample taken at a monotonic timestamp. */
data class SpeedSample(val timestampMs: Long, val downloadedBytes: Long)

/**
 * Computes a sliding-window throughput from cumulative, timestamped samples.
 * Samples older than [windowMs] than the newest sample are ignored.
 */
class SpeedMeter(private val windowMs: Long = DEFAULT_WINDOW_MS) {
    private val samples = ArrayDeque<SpeedSample>()

    init {
        require(windowMs > 0) { "windowMs must be positive" }
    }

    fun add(sample: SpeedSample): Double {
        require(sample.timestampMs >= 0) { "timestampMs must not be negative" }
        require(sample.downloadedBytes >= 0) { "downloadedBytes must not be negative" }
        if (samples.isNotEmpty()) {
            require(sample.timestampMs >= samples.last().timestampMs) { "samples must be chronological" }
            require(sample.downloadedBytes >= samples.last().downloadedBytes) { "bytes must be cumulative" }
        }
        samples.addLast(sample)
        trim(sample.timestampMs)
        return bytesPerSecond()
    }

    fun bytesPerSecond(): Double {
        if (samples.size < 2) return 0.0
        val first = samples.first()
        val last = samples.last()
        val elapsed = last.timestampMs - first.timestampMs
        return if (elapsed > 0) (last.downloadedBytes - first.downloadedBytes) * 1000.0 / elapsed else 0.0
    }

    fun speedBps(): Double = bytesPerSecond()

    fun latestSample(): SpeedSample? = samples.lastOrNull()

    private fun trim(newestTimestampMs: Long) {
        while (samples.size > 1 && newestTimestampMs - samples.first().timestampMs > windowMs) {
            samples.removeFirst()
        }
    }

    companion object {
        const val DEFAULT_WINDOW_MS: Long = 10_000L
    }
}

/** Pure progress and display calculations used by download surfaces. */
object ProgressMath {
    fun percent(downloadedBytes: Long, totalBytes: Long): Int {
        if (totalBytes <= 0) return 0
        return floor(downloadedBytes.coerceAtLeast(0) * 100.0 / totalBytes)
            .toInt().coerceIn(0, 100)
    }

    fun etaSeconds(downloadedBytes: Long, totalBytes: Long, bytesPerSecond: Double): Long? {
        if (totalBytes <= 0 || bytesPerSecond <= 0.0) return null
        val remaining = (totalBytes - downloadedBytes).coerceAtLeast(0)
        if (remaining == 0L) return 0L
        return kotlin.math.ceil(remaining / bytesPerSecond).toLong()
    }

    fun formatPercent(downloadedBytes: Long, totalBytes: Long): String = "${percent(downloadedBytes, totalBytes)}%"

    fun formatEta(seconds: Long?): String {
        if (seconds == null || seconds < 0) return ""
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        val secs = seconds % 60
        return when {
            hours > 0 -> "${hours}h ${minutes}m ${secs}s"
            minutes > 0 -> "${minutes}m ${secs}s"
            else -> "${secs}s"
        }
    }
}

enum class DownloadProgressState { QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED }

/** Maps byte progress to a state without allowing advancing bytes to remain queued. */
object DownloadStateMapper {
    fun map(
        previous: DownloadProgressState,
        previousBytes: Long,
        downloadedBytes: Long,
        totalBytes: Long,
    ): DownloadProgressState {
        val advanced = downloadedBytes > previousBytes
        return when {
            previous == DownloadProgressState.FAILED || previous == DownloadProgressState.PAUSED -> previous
            totalBytes > 0 && downloadedBytes >= totalBytes -> DownloadProgressState.COMPLETED
            advanced -> DownloadProgressState.DOWNLOADING
            else -> previous
        }
    }
}

enum class StallAction { WAIT, RECONNECT_RANGE, RETRY, FAILED }

data class StallDecision(val action: StallAction, val retryDelayMs: Long = 0L)

/** Pure no-progress policy: detect at 15s, reconnect with range, then back off exponentially. */
class StallPolicy(
    private val stallAfterMs: Long = 15_000L,
    private val maxRetries: Int = 3,
    private val retryBaseDelayMs: Long = 1_000L,
) {
    init {
        require(stallAfterMs > 0 && maxRetries >= 0 && retryBaseDelayMs >= 0)
    }

    fun decide(nowMs: Long, lastByteAtMs: Long, retryCount: Int): StallDecision {
        require(nowMs >= lastByteAtMs) { "nowMs must not precede lastByteAtMs" }
        require(retryCount >= 0) { "retryCount must not be negative" }
        if (nowMs - lastByteAtMs < stallAfterMs) return StallDecision(StallAction.WAIT)
        if (retryCount >= maxRetries) return StallDecision(StallAction.FAILED)
        val delay = retryBaseDelayMs * (1L shl retryCount.coerceAtMost(62))
        return StallDecision(
            action = if (retryCount == 0) StallAction.RECONNECT_RANGE else StallAction.RETRY,
            retryDelayMs = delay,
        )
    }
}
