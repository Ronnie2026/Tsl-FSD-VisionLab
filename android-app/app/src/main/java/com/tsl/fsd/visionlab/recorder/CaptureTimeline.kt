package com.tsl.fsd.visionlab.recorder

internal class CaptureTimeline(private val requestedNs: Long) {
    private var startedNs: Long? = null
    private var earliestEstimate: Long? = null
    private var latestEstimate: Long? = null
    var anchorCount = 0
        private set

    val videoZeroNs: Long
        get() = earliestEstimate ?: startedNs ?: requestedNs

    val method: String
        get() = when {
            anchorCount > 0 -> "camerax_recorded_duration"
            startedNs != null -> "camerax_start_callback"
            else -> "recording_request"
        }

    val anchorSpreadNs: Long?
        get() = earliestEstimate?.let { earliest -> latestEstimate?.minus(earliest) }

    fun recordStart(callbackNs: Long) {
        startedNs = callbackNs.coerceAtLeast(requestedNs)
    }

    fun recordProgress(callbackNs: Long, durationNs: Long) {
        if (durationNs <= 0 || callbackNs < requestedNs) return
        // Prefer the smallest offset to reduce the effect of delayed callbacks.
        val candidate = (callbackNs - durationNs).coerceAtLeast(requestedNs)
        earliestEstimate = minOf(earliestEstimate ?: candidate, candidate)
        latestEstimate = maxOf(latestEstimate ?: candidate, candidate)
        anchorCount++
    }

    fun videoSeconds(sampleNs: Long, durationNs: Long): Double =
        (sampleNs - videoZeroNs).coerceIn(0L, durationNs.coerceAtLeast(0L)) / 1_000_000_000.0
}
