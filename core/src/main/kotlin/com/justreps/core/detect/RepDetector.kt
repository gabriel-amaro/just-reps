package com.justreps.core.detect

import com.justreps.core.model.ImuSample

/**
 * Where the workout is, as far as a detector needs to know.
 * - IDLE: waiting for the first set (READY).
 * - IDLE_STRICT: resting between sets; starting a new set needs stronger evidence.
 * - IN_SET: a set is running (ACTIVE / END_CANDIDATE).
 */
enum class DetectorPhase { IDLE, IDLE_STRICT, IN_SET }

/**
 * One or more reps recognised at [detectedAtNanos]. [repTimesNanos] holds the moment each rep happened;
 * several entries mean reps credited retroactively once a pattern was confirmed.
 */
data class RepEvent(val repTimesNanos: List<Long>, val detectedAtNanos: Long)

/** Common contract of the Motion and Tap detectors. Implementations are single-threaded. */
interface RepDetector {
    /** Feeds a sample (in timestamp order per sensor) and returns reps recognised by it, if any. */
    fun onSample(sample: ImuSample): List<RepEvent>

    /** Tells the detector where the workout is. Called on every phase change. */
    fun setPhase(phase: DetectorPhase)

    /** Ignore impacts until this time (used to mask the watch's own vibration). */
    fun suppressUntil(tNanos: Long)

    /** Forget all signal history (mode switch, resume after pause). Learned templates may be kept. */
    fun reset()

    /** Snapshot of internal values for the diagnostic screen. */
    fun debugInfo(): Map<String, String>
}
