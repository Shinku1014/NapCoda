package com.napcoda.app.engine

data class FinalSeekDecision(
    val needSkipNext: Boolean,
    val seekPosMs: Long,
    val overflowDeltaMs: Long
)

object TimingMath {
    fun computeTimerMinutes(remainingMs: Long, endDurationMs: Long): Int {
        val tailGuardMs = minOf(60_000L, (endDurationMs / 2L).coerceAtLeast(0L))
        return ((remainingMs - tailGuardMs) / 60_000L).toInt().coerceAtLeast(1)
    }

    fun computeFinalSeek(
        accumulatedMs: Long,
        remainingMs: Long,
        currentTrackDurationMs: Long
    ): FinalSeekDecision {
        val rawSeek = accumulatedMs - remainingMs
        return when {
            rawSeek < 0L -> FinalSeekDecision(false, 0L, 0L)
            currentTrackDurationMs > 0L && rawSeek >= currentTrackDurationMs ->
                FinalSeekDecision(true, (rawSeek - currentTrackDurationMs).coerceAtLeast(0L), currentTrackDurationMs)
            else -> FinalSeekDecision(false, rawSeek, 0L)
        }
    }
}
