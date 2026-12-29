package com.justreps.core.tap

import com.justreps.core.detect.DetectorPhase
import com.justreps.core.detect.RepDetector
import com.justreps.core.detect.RepEvent
import com.justreps.core.model.ImuSample
import com.justreps.core.model.NANOS_PER_MS
import com.justreps.core.model.SensorType
import com.justreps.core.model.TapSensitivity
import com.justreps.core.params.TapParams
import kotlinx.serialization.Serializable
import kotlin.math.sqrt

/** Thresholds learned from the optional 3–5 tap calibration. */
@Serializable
data class TapCalibration(val peakThreshold: Double, val jerkThreshold: Double)

/**
 * Detects short intentional impacts (a light tap of the watch hand on the thigh) from the
 * mechanical impulse they send through the wrist.
 *
 * Pipeline per accelerometer sample:
 * 1. high-pass: subtract a low-passed gravity estimate, take the magnitude `m`;
 * 2. jerk: magnitude of the change in raw acceleration per second;
 * 3. trigger when `m` and jerk both exceed their thresholds (outside the refractory and masked windows);
 * 4. after [TapParams.settleMs], judge the shape: narrow impulse, fast settling, quiet before, little rotation.
 */
class TapRepDetector(
    private val params: TapParams,
    sensitivity: TapSensitivity = TapSensitivity.MEDIUM,
    calibration: TapCalibration? = null,
) : RepDetector {

    private data class Point(val t: Long, val m: Double, val jerk: Double)
    private data class GyroPoint(val t: Long, val w: Double)
    private data class Candidate(val startT: Long, var peakT: Long, var peak: Double, var jerk: Double)

    var peakThreshold: Double = 0.0; private set
    var jerkThreshold: Double = 0.0; private set

    private val history = ArrayDeque<Point>()
    private val gyroHistory = ArrayDeque<GyroPoint>()
    private val historyNanos = 700 * NANOS_PER_MS

    private var gx = 0.0; private var gy = 0.0; private var gz = 0.0
    private var lastAx = 0.0; private var lastAy = 0.0; private var lastAz = 0.0
    private var lastT = Long.MIN_VALUE
    private var prevJerk = 0.0

    private var pending: Candidate? = null
    private var refractoryUntil = Long.MIN_VALUE
    private var suppressedUntil = Long.MIN_VALUE

    /** Peak and jerk of the last accepted tap (used by calibration and diagnostics). */
    var lastTapPeak = 0.0; private set
    var lastTapJerk = 0.0; private set
    var lastRejectReason: String = "-"; private set
    var acceptedCount = 0; private set
    var rejectedCount = 0; private set

    init { configure(sensitivity, calibration) }

    fun configure(sensitivity: TapSensitivity, calibration: TapCalibration?) {
        val basePeak = calibration?.peakThreshold ?: params.peakThreshold
        val baseJerk = calibration?.jerkThreshold ?: params.jerkThreshold
        peakThreshold = basePeak * sensitivity.thresholdScale
        jerkThreshold = baseJerk * sensitivity.thresholdScale
    }

    override fun onSample(sample: ImuSample): List<RepEvent> {
        if (sample.type == SensorType.GYRO) {
            val w = sqrt(sample.x.toDouble() * sample.x + sample.y.toDouble() * sample.y + sample.z.toDouble() * sample.z)
            gyroHistory.addLast(GyroPoint(sample.tNanos, w))
            while (gyroHistory.isNotEmpty() && gyroHistory.first().t < sample.tNanos - historyNanos) gyroHistory.removeFirst()
            return emptyList()
        }
        val ax = sample.x.toDouble(); val ay = sample.y.toDouble(); val az = sample.z.toDouble()
        val t = sample.tNanos
        if (lastT == Long.MIN_VALUE || t <= lastT) {
            if (lastT == Long.MIN_VALUE) { gx = ax; gy = ay; gz = az }
            lastT = t; lastAx = ax; lastAy = ay; lastAz = az
            return emptyList()
        }
        val dt = ((t - lastT) / 1e9).coerceIn(0.001, 0.1)
        val k = dt / (params.gravityTauSeconds + dt)
        gx += (ax - gx) * k; gy += (ay - gy) * k; gz += (az - gz) * k
        val hx = ax - gx; val hy = ay - gy; val hz = az - gz
        val m = sqrt(hx * hx + hy * hy + hz * hz)
        val dx = ax - lastAx; val dy = ay - lastAy; val dz = az - lastAz
        val jerk = sqrt(dx * dx + dy * dy + dz * dz) / dt
        lastT = t; lastAx = ax; lastAy = ay; lastAz = az

        history.addLast(Point(t, m, jerk))
        while (history.isNotEmpty() && history.first().t < t - historyNanos) history.removeFirst()

        val out = ArrayList<RepEvent>(1)
        val c = pending
        if (c != null) {
            // Track the true peak during the first part of the impulse.
            if (t - c.startT <= 40 * NANOS_PER_MS && m > c.peak) { c.peak = m; c.peakT = t }
            if (jerk > c.jerk && t - c.startT <= 40 * NANOS_PER_MS) c.jerk = jerk
            if (t >= c.peakT + (params.settleMs * NANOS_PER_MS).toLong()) {
                pending = null
                val reason = evaluate(c)
                if (reason == null) {
                    acceptedCount++
                    lastTapPeak = c.peak; lastTapJerk = c.jerk; lastRejectReason = "-"
                    refractoryUntil = c.peakT + (params.refractoryMs * NANOS_PER_MS).toLong()
                    out += RepEvent(listOf(c.peakT), t)
                } else {
                    rejectedCount++
                    lastRejectReason = reason
                    refractoryUntil = c.peakT + 100 * NANOS_PER_MS
                }
            }
        } else if (t >= refractoryUntil && t >= suppressedUntil) {
            val j = maxOf(jerk, prevJerk) // jerk can lead the magnitude by one sample
            if (m > peakThreshold && j > jerkThreshold) {
                pending = Candidate(startT = t, peakT = t, peak = m, jerk = j)
            }
        }
        prevJerk = jerk
        return out
    }

    /** Returns null if the impulse looks like a tap, or the reason it was rejected. */
    private fun evaluate(c: Candidate): String? {
        val half = c.peak * 0.5
        // Width of the contiguous region around the peak above 50 %.
        val pts = history.toList()
        val peakIdx = pts.indexOfFirst { it.t == c.peakT }.takeIf { it >= 0 } ?: return "lost"
        var lo = peakIdx; while (lo > 0 && pts[lo - 1].m >= half) lo--
        var hi = peakIdx; while (hi < pts.size - 1 && pts[hi + 1].m >= half) hi++
        val samplePeriod = if (pts.size > 1) (pts.last().t - pts.first().t) / (pts.size - 1) else 10 * NANOS_PER_MS
        val widthMs = (pts[hi].t - pts[lo].t + samplePeriod) / 1e6
        if (widthMs > params.maxImpulseWidthMs) return "wide"

        val settleStart = c.peakT + ((params.settleMs - 40) * NANOS_PER_MS).toLong()
        val tail = pts.filter { it.t >= settleStart }
        if (tail.isEmpty() || tail.maxOf { it.m } > params.settleFraction * c.peak) return "no-settle"

        val preFrom = c.startT - (params.preQuietMs * NANOS_PER_MS).toLong()
        val preTo = c.startT - 30 * NANOS_PER_MS
        val pre = pts.filter { it.t in preFrom..preTo }
        if (pre.isNotEmpty()) {
            val rms = sqrt(pre.sumOf { it.m * it.m } / pre.size)
            if (rms > params.preQuietFraction * c.peak) return "moving-before"
        }

        val gFrom = c.startT - 100 * NANOS_PER_MS
        val gTo = c.peakT + 100 * NANOS_PER_MS
        val gyroPeak = gyroHistory.filter { it.t in gFrom..gTo }.maxOfOrNull { it.w } ?: 0.0
        if (gyroPeak > params.maxGyroAtImpact) return "rotating"
        return null
    }

    override fun setPhase(phase: DetectorPhase) { /* a tap means the same thing in every phase */ }

    override fun suppressUntil(tNanos: Long) {
        suppressedUntil = maxOf(suppressedUntil, tNanos)
        if (pending != null && pending!!.startT < tNanos) pending = null
    }

    override fun reset() {
        history.clear(); gyroHistory.clear()
        lastT = Long.MIN_VALUE; pending = null
        refractoryUntil = Long.MIN_VALUE; prevJerk = 0.0
    }

    override fun debugInfo(): Map<String, String> = linkedMapOf(
        "peakThr" to "%.1f".format(peakThreshold),
        "jerkThr" to "%.0f".format(jerkThreshold),
        "m" to "%.2f".format(history.lastOrNull()?.m ?: 0.0),
        "lastPeak" to "%.1f".format(lastTapPeak),
        "accepted" to acceptedCount.toString(),
        "rejected" to rejectedCount.toString(),
        "lastReject" to lastRejectReason,
    )

    /** Current high-passed magnitude, for live plotting. */
    fun currentMagnitude(): Double = history.lastOrNull()?.m ?: 0.0
}
