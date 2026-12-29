package com.justreps.core.session

import com.justreps.core.model.NANOS_PER_MS

/**
 * Rest countdown derived from the session state and a monotonic clock. Nothing ticks inside it, so it
 * cannot drift and survives process death (the end time is part of the persisted state).
 */
object RestTimer {

    /** Remaining rest in milliseconds (0 when finished or not resting). */
    fun remainingMs(s: SessionState, nowNanos: Long): Long {
        val end = s.restEndNanos ?: return 0
        val ref = if (s.phase == SetPhase.PAUSED) s.pausedAtNanos ?: nowNanos else nowNanos
        return ((end - ref) / NANOS_PER_MS).coerceAtLeast(0)
    }

    /** Fraction of rest still remaining, 1.0 → 0.0. */
    fun remainingFraction(s: SessionState, nowNanos: Long): Float {
        val start = s.restStartNanos ?: return 0f
        val end = s.restEndNanos ?: return 0f
        val total = (end - start).coerceAtLeast(1)
        return (remainingMs(s, nowNanos) * NANOS_PER_MS / total.toFloat()).coerceIn(0f, 1f)
    }

    /** "1:05" style text. */
    fun format(ms: Long): String {
        val totalSeconds = (ms + 999) / 1000
        return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
    }
}
