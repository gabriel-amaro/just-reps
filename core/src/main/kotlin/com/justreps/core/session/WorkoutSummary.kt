package com.justreps.core.session

import com.justreps.core.model.NANOS_PER_MS

/** What the end-of-workout screen shows, and nothing more. */
data class WorkoutSummary(
    val totalSets: Int,
    val totalReps: Int,
    val durationMs: Long,
    val repsPerSet: List<Int>,
) {
    companion object {
        fun from(s: SessionState, nowNanos: Long): WorkoutSummary {
            val end = s.endedAtNanos ?: nowNanos
            return WorkoutSummary(
                totalSets = s.completedSets.size,
                totalReps = s.completedSets.sumOf { it.reps },
                durationMs = ((end - s.sessionStartNanos) / NANOS_PER_MS).coerceAtLeast(0),
                repsPerSet = s.completedSets.map { it.reps },
            )
        }

        fun formatDuration(ms: Long): String {
            val totalSeconds = ms / 1000
            val h = totalSeconds / 3600
            val m = (totalSeconds % 3600) / 60
            val s = totalSeconds % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
        }
    }
}
