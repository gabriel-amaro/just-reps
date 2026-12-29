package com.justreps.core

import com.justreps.core.model.ImuSample
import com.justreps.core.model.SensorType
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Physically consistent synthetic IMU data for tests.
 *
 * The watch pose is R(t) (device → world) and position p(t). The accelerometer reads specific force
 * Rᵀ(p'' + g·ẑ); the gyroscope reads the body angular velocity. Segments are appended in time and
 * always start and end at the base pose, so the stream is continuous.
 */
class Synth(seed: Int = 1, val accelHz: Double = 100.0, val gyroHz: Double = 100.0, private val noise: Boolean = true) {

    private val rng = Random(seed)
    private val samples = ArrayList<ImuSample>()
    private var tSeconds = 0.0
    /** Base orientation of the watch (device → world). */
    var base: Mat = Mat.identity()
    /** Truth: time of each intended rep (seconds), for assertions. */
    val repTruth = ArrayList<Double>()

    val nowSeconds: Double get() = tSeconds
    val nowNanos: Long get() = (tSeconds * 1e9).toLong()

    /** A segment: local time τ ∈ [0, duration] → pose, position and extra world acceleration. */
    private fun segment(
        duration: Double,
        pose: (Double) -> Mat,
        position: (Double) -> DoubleArray = { doubleArrayOf(0.0, 0.0, 0.0) },
        extraWorldAccel: (Double) -> DoubleArray = { doubleArrayOf(0.0, 0.0, 0.0) },
        extraDeviceAccel: (Double) -> DoubleArray = { doubleArrayOf(0.0, 0.0, 0.0) },
        extraGyro: (Double) -> DoubleArray = { doubleArrayOf(0.0, 0.0, 0.0) },
    ) {
        val start = tSeconds
        val end = start + duration
        val aStep = 1.0 / accelHz
        val gStep = 1.0 / gyroHz
        val h = 1e-3
        // Accelerometer samples.
        var ta = ceilTo(start, aStep)
        while (ta < end) {
            val tau = ta - start
            val r = pose(tau)
            val p0 = position(tau - h); val p1 = position(tau); val p2 = position(tau + h)
            val acc = DoubleArray(3) { (p2[it] - 2 * p1[it] + p0[it]) / (h * h) }
            val ex = extraWorldAccel(tau)
            val world = doubleArrayOf(acc[0] + ex[0], acc[1] + ex[1], acc[2] + ex[2] + 9.81)
            val dev = r.transposeTimes(world)
            val exd = extraDeviceAccel(tau)
            val jitter = if (noise) rng.nextDouble(-0.0005, 0.0005) else 0.0
            add(ta + jitter, SensorType.ACCEL, dev[0] + exd[0] + n(0.05), dev[1] + exd[1] + n(0.05), dev[2] + exd[2] + n(0.05))
            ta += aStep
        }
        // Gyroscope samples (offset by 3 ms like real hardware delivering on another callback).
        var tg = ceilTo(start, gStep) + 0.003
        while (tg < end) {
            val tau = tg - start
            val w = angularVelocity(pose(tau), pose(tau + h), h)
            val exg = extraGyro(tau)
            add(tg, SensorType.GYRO, w[0] + exg[0] + n(0.01), w[1] + exg[1] + n(0.01), w[2] + exg[2] + n(0.01))
            tg += gStep
        }
        tSeconds = end
    }

    private fun ceilTo(t: Double, step: Double): Double = kotlin.math.ceil(t / step - 1e-9) * step

    private fun n(sigma: Double) = if (noise) rng.nextGaussian() * sigma else 0.0

    private fun Random.nextGaussian(): Double {
        val u1 = nextDouble().coerceAtLeast(1e-12); val u2 = nextDouble()
        return sqrt(-2 * kotlin.math.ln(u1)) * cos(2 * PI * u2)
    }

    private fun add(t: Double, type: SensorType, x: Double, y: Double, z: Double) {
        samples += ImuSample((t * 1e9).toLong(), type, x.toFloat(), y.toFloat(), z.toFloat())
    }

    fun build(): List<ImuSample> = samples.sortedBy { it.tNanos }

    // ---------------------------------------------------------------- segments

    fun still(seconds: Double): Synth { segment(seconds, { base }); return this }

    /**
     * Rotation reps (curls, raises): the forearm rotates by [amplitudeRad] about [axisDevice] and back.
     * [concentricFraction] < 0.5 gives a fast lift and slow lowering. The rep instant is the top.
     */
    fun rotationReps(
        count: Int,
        periodS: Double,
        amplitudeRad: Double = 1.6,
        axisDevice: DoubleArray = doubleArrayOf(0.0, 1.0, 0.0),
        concentricFraction: Double = 0.45,
        periodJitter: Double = 0.0,
        amplitudeJitter: Double = 0.0,
    ): Synth {
        val u = normalize(axisDevice)
        repeat(count) {
            val T = periodS * (1 + if (periodJitter > 0) rng.nextDouble(-periodJitter, periodJitter) else 0.0)
            val A = amplitudeRad * (1 + if (amplitudeJitter > 0) rng.nextDouble(-amplitudeJitter, amplitudeJitter) else 0.0)
            repTruth += tSeconds + concentricFraction * T
            val b = base
            segment(T, { tau -> b * Mat.axisAngle(u, A * repWave(tau / T, concentricFraction)) })
        }
        return this
    }

    /** Translation reps (bench press, push-ups): the wrist moves along a world direction, little rotation. */
    fun translationReps(
        count: Int,
        periodS: Double,
        distanceM: Double = 0.4,
        directionWorld: DoubleArray = doubleArrayOf(0.0, 0.0, 1.0),
        concentricFraction: Double = 0.45,
        dwellFraction: Double = 0.0,
        periodJitter: Double = 0.0,
    ): Synth {
        val d = normalize(directionWorld)
        repeat(count) {
            val T = periodS * (1 + if (periodJitter > 0) rng.nextDouble(-periodJitter, periodJitter) else 0.0)
            val moveT = T * (1 - dwellFraction)
            repTruth += tSeconds + concentricFraction * moveT
            val b = base
            segment(T, { b }, { tau ->
                val w = if (tau >= moveT) 0.0 else repWave(tau / moveT, concentricFraction)
                doubleArrayOf(d[0] * distanceM * w, d[1] * distanceM * w, d[2] * distanceM * w)
            })
        }
        return this
    }

    /**
     * A loaded lift (bench press, shoulder press, row) seen from the wrist. World frame: z up.
     *
     * The hand travels [romM] along [directionWorld] (the concentric direction) with distinct tempos
     * for the concentric and eccentric phases and pauses at both ends. Height h ∈ [0, 1] (0 = end of
     * the eccentric, 1 = end of the concentric) drives everything that follows the bar:
     * - translation along [directionWorld], plus a curved drift [driftM]·(1 − h)² along [driftWorld]
     *   (the J-shaped bar path of the bench press);
     * - a rotation of the forearm proportional to h about the world axis [tiltAxisWorld] by [tiltRad]
     *   (frontal-plane forearm tilt; its sign flips between wrists);
     * - a forearm tilt of [midTiltRad]·4h(1 − h) about [midTiltAxisWorld]: zero at both ends of the
     *   range, largest mid-range. In a bench press the forearm is vertical with the bar on the chest
     *   and at lockout, but the elbow lags the bar in between, so the forearm leans the same way on the
     *   way up and on the way down. Orientation is then a non-monotonic function of bar height;
     *   - a forearm wobble bump of [wristRad] about [wristAxisWorld] during the concentric only.
     * [stickingDip] (0–0.3) adds a velocity dip in the middle of the concentric (sticking point).
     * [startsAtTop] = true begins with the eccentric (bench press after the unrack); false begins with
     * the concentric (shoulder press, row). The rep instant is the end of the concentric.
     */
    data class Lift(
        val romM: Double = 0.45,
        val concentricS: Double = 1.0,
        val eccentricS: Double = 1.8,
        val topPauseS: Double = 0.4,
        val bottomPauseS: Double = 0.3,
        val directionWorld: DoubleArray = doubleArrayOf(0.0, 0.0, 1.0),
        val startsAtTop: Boolean = true,
        val tiltAxisWorld: DoubleArray = doubleArrayOf(1.0, 0.0, 0.0),
        val tiltRad: Double = 0.2,
        val midTiltAxisWorld: DoubleArray = doubleArrayOf(0.0, 1.0, 0.0),
        val midTiltRad: Double = 0.0,
        val wristAxisWorld: DoubleArray = doubleArrayOf(0.0, 1.0, 0.0),
        val wristRad: Double = 0.08,
        val driftWorld: DoubleArray = doubleArrayOf(1.0, 0.0, 0.0),
        val driftM: Double = 0.06,
        val stickingDip: Double = 0.0,
        val tempoJitter: Double = 0.1,
        val romJitter: Double = 0.05,
    )

    fun liftReps(count: Int, lift: Lift): Synth {
        val d = normalize(lift.directionWorld)
        val tiltAxis = normalize(lift.tiltAxisWorld)
        val wristAxis = normalize(lift.wristAxisWorld)
        val midAxis = normalize(lift.midTiltAxisWorld)
        val drift = normalize(lift.driftWorld)
        val c3 = lift.stickingDip
        val conNorm = 2 / PI + 2 * c3 / (3 * PI)
        // Height profiles over a phase u ∈ [0, 1]; velocity stays ≥ 0 for c3 ≤ 1/3.
        fun up(u: Double) = ((1 - cos(PI * u)) / PI + c3 * (1 - cos(3 * PI * u)) / (3 * PI)) / conNorm
        fun down(u: Double) = 1 - (1 - cos(PI * u)) / 2
        repeat(count) {
            fun jit(j: Double) = if (j > 0) 1 + rng.nextDouble(-j, j) else 1.0
            val con = lift.concentricS * jit(lift.tempoJitter)
            val ecc = lift.eccentricS * jit(lift.tempoJitter)
            val pt = lift.topPauseS * jit(lift.tempoJitter)
            val pb = lift.bottomPauseS * jit(lift.tempoJitter)
            val rom = lift.romM * jit(lift.romJitter)
            val tilt = lift.tiltRad * jit(0.2)
            val wrist = lift.wristRad * jit(0.3)
            val mid = lift.midTiltRad * jit(0.2)
            // Phase list: (duration, kind) with kind 0 = concentric, 1 = eccentric, 2 = hold.
            val phases = if (lift.startsAtTop) listOf(ecc to 1, pb to 2, con to 0, pt to 2) else listOf(con to 0, pt to 2, ecc to 1, pb to 2)
            val total = phases.sumOf { it.first }
            var conEnd = 0.0
            run { var acc = 0.0; for ((dur, k) in phases) { acc += dur; if (k == 0) conEnd = acc } }
            val conStart = conEnd - con
            repTruth += tSeconds + conEnd
            val h0 = if (lift.startsAtTop) 1.0 else 0.0
            fun height(tau: Double): Double {
                var acc = 0.0
                var h = h0
                for ((dur, k) in phases) {
                    if (tau < acc + dur) {
                        val u = ((tau - acc) / dur).coerceIn(0.0, 1.0)
                        return when (k) { 0 -> up(u); 1 -> down(u); else -> h }
                    }
                    acc += dur
                    h = when (k) { 0 -> 1.0; 1 -> 0.0; else -> h }
                }
                return h
            }
            fun wristBump(tau: Double): Double {
                val u = (tau - conStart) / con
                return if (u <= 0.0 || u >= 1.0) 0.0 else sin(PI * u).let { it * it }
            }
            val b = base
            segment(total,
                pose = { tau ->
                    val h = height(tau)
                    val q = h - h0
                    Mat.axisAngle(tiltAxis, tilt * q) * Mat.axisAngle(midAxis, mid * 4 * h * (1 - h)) *
                        Mat.axisAngle(wristAxis, wrist * wristBump(tau)) * b
                },
                position = { tau ->
                    val h = height(tau)
                    val q = h - h0
                    val j = lift.driftM * ((1 - h) * (1 - h) - (1 - h0) * (1 - h0))
                    DoubleArray(3) { d[it] * rom * q + drift[it] * j }
                })
        }
        return this
    }

    /** Barbell bench press with a random watch orientation; [leftWrist] mirrors the forearm tilt. */
    fun benchLift(r: Random, leftWrist: Boolean, concentricS: Double, eccentricS: Double, romM: Double,
                  topPauseS: Double = 0.4, bottomPauseS: Double = 0.2, stickingDip: Double = 0.0,
                  midTiltRad: Double = r.nextDouble(0.1, 0.35)): Lift {
        val yaw = r.nextDouble(0.0, 2 * PI)
        val head = doubleArrayOf(cos(yaw), sin(yaw), 0.0)      // lifter's head direction (horizontal)
        val lateral = doubleArrayOf(-sin(yaw), cos(yaw), 0.0)
        val side = if (leftWrist) -1.0 else 1.0
        return Lift(
            romM = romM, concentricS = concentricS, eccentricS = eccentricS,
            topPauseS = topPauseS, bottomPauseS = bottomPauseS, startsAtTop = true,
            directionWorld = doubleArrayOf(0.0, 0.0, 1.0),
            tiltAxisWorld = head, tiltRad = side * r.nextDouble(0.03, 0.2),
            midTiltAxisWorld = lateral, midTiltRad = midTiltRad,
            wristAxisWorld = lateral, wristRad = r.nextDouble(0.0, 0.08),
            driftWorld = doubleArrayOf(-head[0], -head[1], 0.0), driftM = r.nextDouble(0.03, 0.1),
            stickingDip = stickingDip,
        )
    }

    /**
     * Dumbbell shoulder press: starts at the shoulders, goes up first. The forearms lean inwards as the
     * dumbbells come together at the top (monotonic tilt, mirrored between wrists) and lean slightly
     * mid-range.
     */
    fun shoulderPressLift(r: Random, leftWrist: Boolean): Lift {
        val yaw = r.nextDouble(0.0, 2 * PI)
        val forward = doubleArrayOf(cos(yaw), sin(yaw), 0.0)
        val lateral = doubleArrayOf(-sin(yaw), cos(yaw), 0.0)
        return Lift(
            romM = r.nextDouble(0.38, 0.55), concentricS = r.nextDouble(0.8, 1.5), eccentricS = r.nextDouble(1.2, 2.2),
            topPauseS = r.nextDouble(0.0, 0.4), bottomPauseS = r.nextDouble(0.1, 0.6), startsAtTop = false,
            tiltAxisWorld = forward, tiltRad = (if (leftWrist) -1.0 else 1.0) * r.nextDouble(0.15, 0.4),
            midTiltAxisWorld = lateral, midTiltRad = r.nextDouble(0.05, 0.2),
            wristAxisWorld = forward, wristRad = r.nextDouble(0.0, 0.06),
            driftWorld = doubleArrayOf(-forward[0], -forward[1], 0.0), driftM = r.nextDouble(0.02, 0.06),
        )
    }

    /**
     * Bent-over row: arms hang, the hand is pulled up towards the hip and lowered. The forearm swings
     * back as the elbow drives (monotonic) and leans slightly sideways mid-range.
     */
    fun bentOverRowLift(r: Random, leftWrist: Boolean): Lift {
        val yaw = r.nextDouble(0.0, 2 * PI)
        val forward = doubleArrayOf(cos(yaw), sin(yaw), 0.0)
        val lateral = doubleArrayOf(-sin(yaw), cos(yaw), 0.0)
        return Lift(
            romM = r.nextDouble(0.25, 0.4), concentricS = r.nextDouble(0.6, 1.1), eccentricS = r.nextDouble(1.0, 1.8),
            topPauseS = r.nextDouble(0.3, 0.8), bottomPauseS = r.nextDouble(0.1, 0.5), startsAtTop = false,
            tiltAxisWorld = lateral, tiltRad = r.nextDouble(0.2, 0.5),
            midTiltAxisWorld = forward, midTiltRad = (if (leftWrist) -1.0 else 1.0) * r.nextDouble(0.05, 0.15),
            wristAxisWorld = lateral, wristRad = r.nextDouble(0.0, 0.06),
            driftWorld = doubleArrayOf(-forward[0], -forward[1], 0.0), driftM = r.nextDouble(0.03, 0.08),
        )
    }

    /**
     * Seated cable row: a horizontal pull with the forearm roughly horizontal, so there is almost no
     * vertical movement; the wrist supinates a little as it comes in.
     */
    fun cableRowLift(r: Random, leftWrist: Boolean): Lift {
        val yaw = r.nextDouble(0.0, 2 * PI)
        val towardBody = doubleArrayOf(cos(yaw), sin(yaw), 0.0)
        return Lift(
            romM = r.nextDouble(0.3, 0.45), concentricS = r.nextDouble(0.7, 1.2), eccentricS = r.nextDouble(1.0, 2.0),
            topPauseS = r.nextDouble(0.2, 0.7), bottomPauseS = r.nextDouble(0.1, 0.5), startsAtTop = false,
            directionWorld = doubleArrayOf(towardBody[0], towardBody[1], r.nextDouble(-0.08, 0.08)),
            tiltAxisWorld = towardBody, tiltRad = (if (leftWrist) -1.0 else 1.0) * r.nextDouble(0.1, 0.3),
            midTiltAxisWorld = doubleArrayOf(0.0, 0.0, 1.0), midTiltRad = r.nextDouble(0.0, 0.1),
            wristRad = 0.0, driftM = 0.0,
        )
    }

    /**
     * Dumbbell curl with the wrist really moving: the forearm rotates by ~1.6–2.3 rad about the elbow
     * (a monotonic function of the lift) while the wrist rises and comes forward on an arc.
     */
    fun curlLift(r: Random, leftWrist: Boolean): Lift {
        val yaw = r.nextDouble(0.0, 2 * PI)
        val forward = doubleArrayOf(cos(yaw), sin(yaw), 0.0)
        val lateral = doubleArrayOf(-sin(yaw), cos(yaw), 0.0)
        return Lift(
            romM = r.nextDouble(0.25, 0.4), concentricS = r.nextDouble(0.7, 1.3), eccentricS = r.nextDouble(1.0, 2.2),
            topPauseS = r.nextDouble(0.0, 0.5), bottomPauseS = r.nextDouble(0.0, 0.4), startsAtTop = false,
            tiltAxisWorld = lateral, tiltRad = r.nextDouble(1.6, 2.3),
            midTiltAxisWorld = forward, midTiltRad = (if (leftWrist) -1.0 else 1.0) * r.nextDouble(0.0, 0.15),
            wristRad = 0.0,
            driftWorld = forward, driftM = -r.nextDouble(0.1, 0.2),
        )
    }

    /** A single, isolated movement (adjusting a seat, picking up a dumbbell). */
    fun isolatedMove(durationS: Double = 1.2, amplitudeRad: Double = 1.2, axisDevice: DoubleArray = doubleArrayOf(1.0, 0.0, 0.0)): Synth {
        val u = normalize(axisDevice)
        val b = base
        segment(durationS, { tau -> b * Mat.axisAngle(u, amplitudeRad * repWave(tau / durationS, 0.5)) }, { tau ->
            val w = repWave(tau / durationS, 0.5)
            doubleArrayOf(0.15 * w, 0.0, 0.25 * w)
        })
        return this
    }

    /** Walking: arm swing at [swingPeriodS] plus a sharp heel-strike impact every half swing. */
    fun walking(seconds: Double, swingPeriodS: Double = 1.1, swingRad: Double = 0.5, impact: Double = 4.0): Synth {
        val cycles = kotlin.math.max(1, (seconds / swingPeriodS).toInt())
        val dur = cycles * swingPeriodS
        val step = swingPeriodS / 2
        val b = base
        segment(dur, { tau -> b * Mat.axisAngle(doubleArrayOf(0.0, 1.0, 0.0), swingRad * sin(2 * PI * tau / swingPeriodS)) },
            extraWorldAccel = { tau ->
                val k = tau / step
                val phase = (k - kotlin.math.floor(k)) * step // seconds since last strike
                val pulse = impact * exp(-0.5 * ((phase - 0.03) / 0.02).let { it * it }) -
                    0.4 * impact * exp(-0.5 * ((phase - 0.09) / 0.03).let { it * it })
                doubleArrayOf(0.0, 0.0, pulse)
            })
        return this
    }

    /**
     * Taps on the thigh, wrist otherwise still. [peak] is the impulse peak (m/s²) along the device
     * z axis; the impulse is a 20 ms half-sine followed by a short damped ring.
     */
    fun taps(count: Int, intervalS: Double, peak: Double = 14.0, doubleBounceMs: Double? = null): Synth {
        repeat(count) {
            val lead = intervalS / 2
            repTruth += tSeconds + lead
            val b = base
            segment(intervalS, { b }, extraDeviceAccel = { tau ->
                var v = impulse(tau - lead, peak)
                if (doubleBounceMs != null) v += impulse(tau - lead - doubleBounceMs / 1000.0, peak * 0.6)
                doubleArrayOf(0.2 * v, -0.3 * v, v)
            }, extraGyro = { tau ->
                val v = impulse(tau - lead, peak) / peak
                doubleArrayOf(0.5 * v, 0.0, 0.0)
            })
        }
        return this
    }

    private fun impulse(t: Double, peak: Double): Double {
        if (t < 0) return 0.0
        val pulse = if (t < 0.02) peak * sin(PI * t / 0.02) else 0.0
        val ring = if (t >= 0.02) -0.35 * peak * exp(-(t - 0.02) / 0.012) * sin(2 * PI * 60 * (t - 0.02)) else 0.0
        return pulse + ring
    }

    /** Smooth arm swings with high acceleration but no impact (should never count as taps). */
    fun armSwings(count: Int, periodS: Double = 1.0, distanceM: Double = 0.3): Synth {
        val b = base
        repeat(count) {
            segment(periodS, { tau -> b * Mat.axisAngle(doubleArrayOf(1.0, 0.0, 0.0), 0.8 * repWave(tau / periodS, 0.5)) },
                { tau -> val w = repWave(tau / periodS, 0.5); doubleArrayOf(distanceM * w, 0.0, 0.0) })
        }
        return this
    }

    companion object {
        /** 0 → 1 → 0 over one cycle, smooth, with an adjustable rising fraction. */
        fun repWave(x: Double, rise: Double): Double {
            val c = x.coerceIn(0.0, 1.0)
            return if (c < rise) (1 - cos(PI * c / rise)) / 2 else (1 + cos(PI * (c - rise) / (1 - rise))) / 2
        }

        fun normalize(v: DoubleArray): DoubleArray {
            val n = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
            return doubleArrayOf(v[0] / n, v[1] / n, v[2] / n)
        }

        /** Body angular velocity from two poses h seconds apart: log(R0ᵀ R1) / h. */
        fun angularVelocity(r0: Mat, r1: Mat, h: Double): DoubleArray {
            val d = r0.transpose() * r1
            val m = d.m
            val tr = (m[0] + m[4] + m[8] - 1) / 2
            val angle = acos(tr.coerceIn(-1.0, 1.0))
            if (angle < 1e-9) return doubleArrayOf(0.0, 0.0, 0.0)
            val k = angle / (2 * sin(angle))
            return doubleArrayOf(k * (m[7] - m[5]) / h, k * (m[2] - m[6]) / h, k * (m[3] - m[1]) / h)
        }

        /** A random but reproducible watch orientation. */
        fun randomOrientation(seed: Int): Mat {
            val r = Random(seed)
            val axis = normalize(doubleArrayOf(r.nextDouble(-1.0, 1.0), r.nextDouble(-1.0, 1.0), r.nextDouble(-1.0, 1.0)))
            return Mat.axisAngle(axis, r.nextDouble(0.0, PI))
        }
    }
}

/** Minimal 3×3 row-major matrix. */
class Mat(val m: DoubleArray) {
    operator fun times(o: Mat): Mat {
        val r = DoubleArray(9)
        for (i in 0 until 3) for (j in 0 until 3) {
            var s = 0.0
            for (k in 0 until 3) s += m[i * 3 + k] * o.m[k * 3 + j]
            r[i * 3 + j] = s
        }
        return Mat(r)
    }

    fun transpose(): Mat = Mat(doubleArrayOf(m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8]))

    /** Rᵀ · v */
    fun transposeTimes(v: DoubleArray): DoubleArray = doubleArrayOf(
        m[0] * v[0] + m[3] * v[1] + m[6] * v[2],
        m[1] * v[0] + m[4] * v[1] + m[7] * v[2],
        m[2] * v[0] + m[5] * v[1] + m[8] * v[2],
    )

    companion object {
        fun identity() = Mat(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0))

        fun axisAngle(axis: DoubleArray, angle: Double): Mat {
            val (x, y, z) = Triple(axis[0], axis[1], axis[2])
            val c = cos(angle); val s = sin(angle); val t = 1 - c
            return Mat(doubleArrayOf(
                t * x * x + c, t * x * y - s * z, t * x * z + s * y,
                t * x * y + s * z, t * y * y + c, t * y * z - s * x,
                t * x * z - s * y, t * y * z + s * x, t * z * z + c,
            ))
        }
    }
}
