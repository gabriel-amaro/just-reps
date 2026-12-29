package com.justreps.core.tap

import com.justreps.core.model.ImuSample
import com.justreps.core.model.TapSensitivity
import com.justreps.core.params.TapParams
import com.justreps.core.signal.SignalMath

/**
 * Optional calibration: the user gives 3–5 light taps; thresholds are set to a fraction of their median
 * strength. The result is clamped so calibration can never demand a hard hit.
 */
class TapCalibrator(private val params: TapParams, val targetTaps: Int = 5, val minTaps: Int = 3) {

    private val detector = TapRepDetector(
        params.copy(
            peakThreshold = params.calibrationMinThreshold * 0.8,
            jerkThreshold = params.jerkThreshold * 0.4,
        ),
        TapSensitivity.MEDIUM,
    )
    private val peaks = mutableListOf<Double>()
    private val jerks = mutableListOf<Double>()

    val tapsRecorded: Int get() = peaks.size
    val isComplete: Boolean get() = peaks.size >= targetTaps

    /** Returns true when this sample completed a calibration tap. */
    fun onSample(sample: ImuSample): Boolean {
        if (isComplete) return false
        val events = detector.onSample(sample)
        if (events.isEmpty()) return false
        peaks += detector.lastTapPeak
        jerks += detector.lastTapJerk
        return true
    }

    fun suppressUntil(tNanos: Long) = detector.suppressUntil(tNanos)

    /** The learned thresholds, or null if fewer than [minTaps] taps were recorded. */
    fun result(): TapCalibration? {
        if (peaks.size < minTaps) return null
        val peak = (params.calibrationFraction * SignalMath.median(peaks))
            .coerceIn(params.calibrationMinThreshold, params.calibrationMaxThreshold)
        val jerk = (0.5 * SignalMath.median(jerks)).coerceIn(100.0, 600.0)
        return TapCalibration(peak, jerk)
    }
}
