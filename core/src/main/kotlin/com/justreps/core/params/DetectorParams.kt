package com.justreps.core.params

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Every tunable number used by the detectors and the set state machine.
 * Defaults are starting points, to be refined with recordings from real workouts
 * (see docs/ALGORITHMS.md for what each one does).
 */
@Serializable
data class DetectorParams(
    val motion: MotionParams = MotionParams(),
    val tap: TapParams = TapParams(),
    val set: SetParams = SetParams(),
) {
    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        val json = Json {
            prettyPrint = true
            encodeDefaults = true
            ignoreUnknownKeys = true
        }

        fun fromJson(text: String): DetectorParams = json.decodeFromString(serializer(), text)
    }
}

@Serializable
data class MotionParams(
    /** Uniform processing rate after resampling. */
    val sampleRateHz: Double = 50.0,
    /** Analysis window length. Must hold ~2 cycles of the slowest rep. */
    val windowSeconds: Double = 12.0,
    /** How often the window is re-analysed. */
    val analysisIntervalSeconds: Double = 0.25,
    /** Shortest and longest rep period accepted. */
    val minPeriodSeconds: Double = 0.6,
    val maxPeriodSeconds: Double = 5.0,
    /** Period assumed before periodicity is known. */
    val defaultPeriodSeconds: Double = 2.0,
    /** Moving-average smoothing applied to projected channels. */
    val smoothingSeconds: Double = 0.16,
    /** Gravity estimator time constants (with / without gyroscope). */
    val gravityTauSeconds: Double = 1.0,
    val gravityTauNoGyroSeconds: Double = 0.4,
    /** Minimum peak prominence per channel, in channel units. */
    val minProminenceVelocity: Double = 0.15,
    val minProminenceGyro: Double = 0.6,
    val minProminenceTilt: Double = 0.12,
    /** Prominence threshold as a fraction of the reference amplitude (window range or set template). */
    val prominenceFractionIdle: Double = 0.35,
    val prominenceFractionCounting: Double = 0.4,
    /** Set confirmation: consecutive consistent cycles needed (normal / during rest). */
    val confirmCycles: Int = 3,
    val confirmCyclesStrict: Int = 4,
    /** Set confirmation: minimum normalised autocorrelation of the chosen channel. */
    val minPeriodicityScore: Double = 0.45,
    val minPeriodicityScoreStrict: Double = 0.55,
    /** Set confirmation: max ratio between the longest and shortest interval of the candidate cycles. */
    val maxIntervalRatio: Double = 1.7,
    /** Set confirmation: max ratio between the largest and smallest candidate prominence. */
    val maxAmplitudeRatio: Double = 2.5,
    /** While counting: a new rep must be at least this fraction of the template period after the last one. */
    val minSpacingFraction: Double = 0.45,
    /** While counting: amplitude window relative to the set template. */
    val maxAmplitudeFactorCounting: Double = 3.0,
    /** While counting: after a gap longer than this × period, a rep needs a consistent follower to count. */
    val resumeGapFactor: Double = 1.8,
    /** EMA weight for template adaptation within a set. */
    val templateAdaptation: Double = 0.25,
    /** Channel switching hysteresis: a channel must beat the current one by this score margin. */
    val channelSwitchMargin: Double = 0.15,
    /** Walking rejection: step periodicity and impact sharpness thresholds. */
    val walkStepMinSeconds: Double = 0.3,
    val walkStepMaxSeconds: Double = 0.8,
    val walkMinStepScore: Double = 0.4,
    val walkMinImpactStd: Double = 0.3,
    /** Impact energy relative to the smooth movement band; reps stay well below, walking above. */
    val walkMinImpactRatio: Double = 0.5,
)

@Serializable
data class TapParams(
    /** High-passed acceleration magnitude a tap must exceed (m/s², before sensitivity scaling). */
    val peakThreshold: Double = 7.0,
    /** Jerk a tap must exceed (m/s³, before sensitivity scaling). */
    val jerkThreshold: Double = 250.0,
    /** Gravity low-pass time constant used for the high-pass. */
    val gravityTauSeconds: Double = 0.3,
    /** Max time the impulse stays above 50 % of its peak. */
    val maxImpulseWidthMs: Double = 80.0,
    /** Time after the peak by which the signal must have settled. */
    val settleMs: Double = 150.0,
    /** Settled means below this fraction of the peak. */
    val settleFraction: Double = 0.35,
    /** Quiet window before the impact, and the max RMS allowed in it as a fraction of the peak. */
    val preQuietMs: Double = 300.0,
    val preQuietFraction: Double = 0.3,
    /** Max wrist rotation rate around the impact (rad/s). */
    val maxGyroAtImpact: Double = 6.0,
    /** No second tap is accepted within this time. */
    val refractoryMs: Double = 300.0,
    /** Calibration: threshold = fraction × median calibration peak, clamped. */
    val calibrationFraction: Double = 0.55,
    val calibrationMinThreshold: Double = 3.5,
    val calibrationMaxThreshold: Double = 12.0,
)

@Serializable
data class SetParams(
    /** ACTIVE → END_CANDIDATE after max(min, factor × median rep interval) without reps. */
    val endCandidateMinMs: Long = 3_000,
    val endCandidateFactor: Double = 2.0,
    /** END_CANDIDATE → REST after clamp(factor × median interval, min, max), default before rhythm is known. */
    val endTimeoutDefaultMs: Long = 6_000,
    val endTimeoutMinMs: Long = 5_000,
    val endTimeoutMaxMs: Long = 12_000,
    val endTimeoutFactor: Double = 2.5,
    /** A Tap set that ends with exactly one rep is treated as an accidental tap. */
    val discardSingleTapSet: Boolean = true,
)
