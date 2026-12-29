package com.justreps.session

import com.justreps.core.engine.EngineLogEntry
import com.justreps.core.model.CountMode
import com.justreps.core.model.ImuSample
import com.justreps.core.model.TapSensitivity
import com.justreps.core.session.SessionState
import com.justreps.core.tap.TapCalibration
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/**
 * The session manager talks to the platform only through these small interfaces, so it can be
 * unit-tested on the JVM with fakes (see WorkoutSessionManagerTest).
 */
fun interface MonotonicClock {
    /** Monotonic time in nanoseconds, same base as sensor timestamps (elapsedRealtimeNanos). */
    fun nowNanos(): Long
}

/** Sampling setup per mode. Motion resamples to 50 Hz anyway; Tap needs short impulses at 100 Hz. */
data class SensorConfig(val samplingPeriodUs: Int, val maxReportLatencyUs: Int) {
    companion object {
        fun forMode(mode: CountMode) = when (mode) {
            CountMode.MOTION -> SensorConfig(samplingPeriodUs = 20_000, maxReportLatencyUs = 100_000)
            CountMode.TAP -> SensorConfig(samplingPeriodUs = 10_000, maxReportLatencyUs = 0)
        }
    }
}

interface SampleSource {
    val hasAccelerometer: Boolean
    val hasGyroscope: Boolean
    /** Cold flow: sensors are registered while collected and released when collection stops. */
    fun samples(config: SensorConfig): Flow<ImuSample>
}

/** Haptic feedback. Each call returns how long the vibration lasts (ms), to mask the detectors. */
interface Haptics {
    fun rep(): Long
    fun setEnded(): Long
    fun restComplete(): Long
    /** The set reached its target reps. Replaces the rep tick for that rep. */
    fun targetReached(): Long
}

/** Optional raw-data recorder (debug builds only). */
interface SessionRecorder {
    fun onSample(sample: ImuSample)
    fun onLog(entry: EngineLogEntry)
    fun close(finalState: SessionState?)
}

/** The target reps live in [SessionState.targetReps] (default null), so snapshots saved before targets existed still restore. */
@Serializable
data class SessionSnapshot(
    val state: SessionState,
    val tapSensitivity: TapSensitivity,
    val tapCalibration: TapCalibration? = null,
    val repHaptics: Boolean = true,
    /** Monotonic time of the save; a later boot has a smaller clock, which invalidates the snapshot. */
    val savedAtNanos: Long,
)

interface SnapshotStore {
    fun save(snapshot: SessionSnapshot)
    fun load(): SessionSnapshot?
    fun clear()
}

data class StartConfig(
    val mode: CountMode,
    val restMs: Long,
    val tapSensitivity: TapSensitivity,
    val tapCalibration: TapCalibration?,
    val repHaptics: Boolean,
    /** Target reps per set; null = no target. */
    val targetReps: Int? = null,
)
