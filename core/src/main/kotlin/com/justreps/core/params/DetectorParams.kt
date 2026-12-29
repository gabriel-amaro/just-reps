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
    val windowSeconds: Double = 15.0,
    /** How often the window is re-analysed. */
    val analysisIntervalSeconds: Double = 0.25,
    /** Shortest and longest rep period accepted. */
    val minPeriodSeconds: Double = 0.6,
    val maxPeriodSeconds: Double = 6.0,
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
    /**
     * Set confirmation: max ratio between the largest and smallest candidate swing (peak-to-trough,
     * re-measured on the current window so that every candidate is measured completely).
     */
    val maxAmplitudeRatio: Double = 2.5,
    /**
     * Set confirmation: the smaller drop on either side of every earlier candidate must be at least
     * this fraction of the median swing. Rejects the rest level just before the first descent (flat on
     * one side) and the first swings of walking.
     */
    val minTwoSidedness: Double = 0.35,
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
    /**
     * Use the VERTICAL channel: acceleration projected on the gravity direction, integrated to the
     * wrist's vertical velocity (positive up). It distinguishes up from down, so every rep is one
     * cycle, and it anchors the sign of the other channels. Turn off only to compare recordings.
     */
    val verticalChannel: Boolean = true,
    /**
     * Two lobes per rep: a channel whose significant peaks over the window (or whose set candidates)
     * have a median spacing below this fraction of its own autocorrelation period sees each rep twice
     * (e.g. once per phase) and is not chosen; candidates that fail it set the channel aside for one
     * window length. Also bounds template period adaptation to intervals of [this, 1/this] × period.
     */
    val minIntervalToPeriod: Double = 0.7,
    /**
     * Half-period trap: a channel with period P is a harmonic (it sees the two phases of one rep as
     * two events) when another moving channel's autocorrelation is at most this at lag P and at least
     * [minPeriodicityScore] at lag 2P. Anti-correlation after P means the two halves of that channel's
     * cycle are opposite movements (up and down) of one rep; a value near 1 would mean two genuine
     * reps, which must not be merged. Harmonic channels are not used.
     */
    val harmonicMaxHalfCorrelation: Double = 0.0,
    /**
     * Phase anchoring: a projected channel whose correlation with the vertical velocity (TILT: with the
     * vertical displacement) is ≤ −this is sign-flipped, so peaks fall on the upward phase of every rep
     * and every set. Weaker correlations keep the previous sign. Never applied to the channel of a set
     * being counted.
     */
    val phaseAnchorMinCorrelation: Double = 0.4,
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
    /**
     * Once a set reaches the target reps it ends after max(min, factor × median rep interval) without
     * reps (capped at the normal end timeout) instead of the normal inactivity wait.
     */
    val targetGraceMs: Long = 2_000,
    val targetGraceFactor: Double = 1.5,
)
