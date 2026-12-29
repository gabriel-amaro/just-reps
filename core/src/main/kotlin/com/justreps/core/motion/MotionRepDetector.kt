package com.justreps.core.motion

import com.justreps.core.detect.DetectorPhase
import com.justreps.core.detect.RepDetector
import com.justreps.core.detect.RepEvent
import com.justreps.core.model.ImuSample
import com.justreps.core.model.secondsToNanos
import com.justreps.core.params.MotionParams
import com.justreps.core.signal.GravityFilter
import com.justreps.core.signal.ImuFrame
import com.justreps.core.signal.SignalMath
import com.justreps.core.signal.UniformResampler
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Exercise-agnostic rep counter for movements of the arm wearing the watch.
 *
 * Every [MotionParams.analysisIntervalSeconds] the last [MotionParams.windowSeconds] of motion are
 * analysed. Four candidate channels are derived from the IMU. Three are reduced to 1-D by projecting
 * onto their principal axis (so orientation and wrist do not matter):
 * - VELOCITY: linear acceleration integrated over the window and linearly detrended (presses, rows);
 * - GYRO: angular velocity (curls, raises: rotation);
 * - TILT: direction of gravity in the device frame (slow rotations).
 * The fourth needs no projection because gravity gives it an absolute axis and sign:
 * - VERTICAL: acceleration along the gravity direction, integrated and detrended = vertical velocity
 *   of the wrist, positive upwards. Up and down are opposite, so one rep is exactly one cycle.
 *
 * The channel with the strongest autocorrelation gives the rep period. A channel that sees the two
 * phases of one rep (up and down) as two events is not used: either its period is half a cycle of
 * another channel that is inverted after that period (harmonic), or its significant peaks come about
 * twice per period (lobed). The sign of the projected channels is anchored to the vertical channel,
 * so peaks fall on the upward phase of the movement. Peaks with enough prominence are rep candidates.
 * A set is confirmed only after N consecutive candidates with consistent period and amplitude; those
 * first reps are then credited retroactively. Once confirmed, each new peak that matches the set
 * template counts immediately.
 */
class MotionRepDetector(private val p: MotionParams) : RepDetector {

    companion object {
        const val VELOCITY = 0
        const val GYRO = 1
        const val TILT = 2
        const val VERTICAL = 3
        const val CHANNELS = 4
        val CHANNEL_NAMES = listOf("velocity", "gyro", "tilt", "vertical")
    }

    /**
     * A rep candidate. [prominence] is the smaller drop on either side (the acceptance gate) and
     * [swing] the larger one, i.e. the peak-to-trough amplitude. A peak is accepted as soon as its
     * right side has dropped enough, so its prominence is often still growing; the swing, measured on
     * the complete left side, is the stable amplitude used by the set template.
     */
    data class Peak(val tNanos: Long, val prominence: Double, val channel: Int, val swing: Double = prominence)

    /**
     * [dec] is the half-rate signal used for autocorrelation and [lag] its period in those samples
     * (0 when no period was found). [lobed]: the channel shows about two significant peaks per period.
     */
    private class ChannelResult(val projected: DoubleArray, val score: Double, val periodS: Double, val std: Double,
                                val dec: DoubleArray = DoubleArray(0), val lag: Int = 0, val lobed: Boolean = false)

    private val fs = p.sampleRateHz
    private val resampler = UniformResampler(fs)
    private val gravity = GravityFilter(p.gravityTauSeconds, p.gravityTauNoGyroSeconds)
    private val cap = (p.windowSeconds * fs).roundToInt()
    private val analysisEvery = max(1, (p.analysisIntervalSeconds * fs).roundToInt())
    private val smoothWidth = max(1, (p.smoothingSeconds * fs).roundToInt())

    // Ring buffers (chronological order is head-count .. head-1).
    private val tBuf = LongArray(cap)
    private val ch = Array(3) { Array(3) { DoubleArray(cap) } } // [channel][axis][i]
    private val amagBuf = DoubleArray(cap)
    /** Raw acceleration projected on the unit gravity estimate (m/s², ≈ 9.81 + vertical linear accel). */
    private val vertBuf = DoubleArray(cap)
    private val gyroValidBuf = BooleanArray(cap)
    private var head = 0
    private var count = 0

    private var lastFrameT = Long.MIN_VALUE
    private var framesSinceAnalysis = 0
    private val axes = arrayOfNulls<DoubleArray>(3)
    private var currentChannel = -1

    // Set logic.
    private var phase = DetectorPhase.IDLE
    private var confirmed = false
    private val candidates = ArrayList<Peak>()
    private var lastPeakT = Long.MIN_VALUE
    private var lastRepT = Long.MIN_VALUE
    private var templatePeriodS = 0.0
    private var templateAmp = 0.0
    private var templateChannel = -1
    private var priorPeriodS = 0.0
    private var priorAmp = 0.0
    private var priorChannel = -1
    private var pendingResume: Peak? = null
    /** Peaks at or before this time belong to a finished set and are never re-used. */
    private var barrierT = Long.MIN_VALUE
    private var lastAnalysedChannel = -1
    /** A channel whose set candidates came twice per autocorrelation period is not used until then. */
    private val lobedUntil = LongArray(CHANNELS) { Long.MIN_VALUE }

    // Diagnostics.
    private var dbgScores = DoubleArray(CHANNELS)
    private var dbgHarmonic = BooleanArray(CHANNELS)
    private val dbgLobed = BooleanArray(CHANNELS)
    private var dbgPeriods = DoubleArray(CHANNELS)
    private var dbgPeriod = 0.0
    private var dbgThreshold = 0.0
    private var dbgWalking = false
    private var dbgSignal: DoubleArray? = null
    private var dbgRejected = 0
    /** Why the last candidate or set was rejected (diagnostics). */
    private var dbgReject = "-"

    private fun reject(reason: String): RepEvent? {
        dbgRejected++
        dbgReject = reason
        return null
    }

    /** Latest projected signal of the chosen channel and its peak threshold (diagnostics). */
    fun debugSignal(): Pair<DoubleArray, Double>? = dbgSignal?.let { it to dbgThreshold }

    override fun onSample(sample: ImuSample): List<RepEvent> {
        val frames = resampler.push(sample)
        if (frames.isEmpty()) return emptyList()
        var out: MutableList<RepEvent>? = null
        for (f in frames) {
            val ev = processFrame(f)
            if (ev.isNotEmpty()) {
                if (out == null) out = ArrayList()
                out.addAll(ev)
            }
        }
        return out ?: emptyList()
    }

    private fun processFrame(f: ImuFrame): List<RepEvent> {
        val dt = if (lastFrameT == Long.MIN_VALUE) 1.0 / fs else ((f.tNanos - lastFrameT) / 1e9).coerceIn(1e-4, 0.2)
        lastFrameT = f.tNanos
        gravity.update(f.ax, f.ay, f.az, f.gx, f.gy, f.gz, dt, f.hasGyro)
        val lx = f.ax - gravity.gx; val ly = f.ay - gravity.gy; val lz = f.az - gravity.gz
        val gNorm = sqrt(gravity.gx * gravity.gx + gravity.gy * gravity.gy + gravity.gz * gravity.gz).coerceAtLeast(1e-6)

        tBuf[head] = f.tNanos
        // Linear acceleration; integrated to velocity per window in analyse().
        ch[VELOCITY][0][head] = lx; ch[VELOCITY][1][head] = ly; ch[VELOCITY][2][head] = lz
        ch[GYRO][0][head] = f.gx; ch[GYRO][1][head] = f.gy; ch[GYRO][2][head] = f.gz
        ch[TILT][0][head] = gravity.gx / gNorm; ch[TILT][1][head] = gravity.gy / gNorm; ch[TILT][2][head] = gravity.gz / gNorm
        amagBuf[head] = sqrt(f.ax * f.ax + f.ay * f.ay + f.az * f.az)
        vertBuf[head] = (f.ax * gravity.gx + f.ay * gravity.gy + f.az * gravity.gz) / gNorm
        gyroValidBuf[head] = f.hasGyro
        head = (head + 1) % cap
        if (count < cap) count++

        framesSinceAnalysis++
        if (framesSinceAnalysis >= analysisEvery && count >= (2.0 * fs).toInt()) {
            framesSinceAnalysis = 0
            return analyse(f.tNanos)
        }
        return emptyList()
    }

    private fun chrono(buf: DoubleArray): DoubleArray {
        val out = DoubleArray(count)
        val start = (head - count + cap) % cap
        for (i in 0 until count) out[i] = buf[(start + i) % cap]
        return out
    }

    private fun chronoTimes(): LongArray {
        val out = LongArray(count)
        val start = (head - count + cap) % cap
        for (i in 0 until count) out[i] = tBuf[(start + i) % cap]
        return out
    }

    /**
     * Velocity from acceleration without the overshoot of a leaky integrator: integrate across the
     * window, then remove the best-fit line (accelerometer bias and gravity-estimate error).
     */
    private fun integrateDetrended(a: DoubleArray): DoubleArray {
        val n = a.size
        val v = DoubleArray(n)
        val dt = 1.0 / fs
        var acc = 0.0
        for (i in 0 until n) { acc += a[i] * dt; v[i] = acc }
        var sx = 0.0; var sy = 0.0; var sxx = 0.0; var sxy = 0.0
        for (i in 0 until n) { sx += i; sy += v[i]; sxx += i.toDouble() * i; sxy += i * v[i] }
        val den = n * sxx - sx * sx
        val slope = if (den != 0.0) (n * sxy - sx * sy) / den else 0.0
        val icpt = (sy - slope * sx) / n
        for (i in 0 until n) v[i] -= icpt + slope * i
        return v
    }

    private fun floorFor(c: Int) = when (c) {
        VELOCITY, VERTICAL -> p.minProminenceVelocity
        GYRO -> p.minProminenceGyro
        else -> p.minProminenceTilt
    }

    private fun analyse(now: Long): List<RepEvent> {
        val n = count
        val times = chronoTimes()
        val gyroValid = run {
            val start = (head - count + cap) % cap
            var valid = 0
            for (i in 0 until count) if (gyroValidBuf[(start + i) % cap]) valid++
            valid > count / 2
        }

        val results = arrayOfNulls<ChannelResult>(CHANNELS)
        // Vertical channel first: it anchors the sign of the others.
        val vertical = if (p.verticalChannel) SignalMath.movingAverage(SignalMath.demean(integrateDetrended(chrono(vertBuf))), smoothWidth) else null
        if (vertical != null) results[VERTICAL] = periodicityOf(VERTICAL, vertical)
        val verticalUsable = results[VERTICAL]?.let { it.std >= floorFor(VERTICAL) * 0.25 } == true
        var flippedChosen = false
        for (c in 0 until 3) {
            if (c == GYRO && !gyroValid) continue
            var xs = chrono(ch[c][0]); var ys = chrono(ch[c][1]); var zs = chrono(ch[c][2])
            if (c == VELOCITY) {
                xs = integrateDetrended(xs); ys = integrateDetrended(ys); zs = integrateDetrended(zs)
            }
            var axis = SignalMath.principalAxis(xs, ys, zs, axes[c]) ?: continue
            var x = SignalMath.movingAverage(SignalMath.demean(DoubleArray(n) { xs[it] * axis[0] + ys[it] * axis[1] + zs[it] * axis[2] }), smoothWidth)
            // Phase anchoring: the principal axis has no natural sign, so make the projection rise with
            // the wrist (TILT, an angle, is compared with vertical displacement instead of velocity).
            // Never while a set is being counted on this channel: a flip would shift the peaks by half a cycle.
            val locked = confirmed && c == templateChannel
            if (vertical != null && verticalUsable && !locked) {
                val ref = if (c == TILT) SignalMath.demean(integrateDetrended(vertical)) else vertical
                if (SignalMath.correlation(x, ref) <= -p.phaseAnchorMinCorrelation) {
                    axis = doubleArrayOf(-axis[0], -axis[1], -axis[2])
                    x = DoubleArray(n) { -x[it] }
                    if (c == lastAnalysedChannel && !confirmed) flippedChosen = true
                }
            }
            axes[c] = axis
            results[c] = periodicityOf(c, x)
        }
        for (c in 0 until CHANNELS) {
            dbgScores[c] = results[c]?.score ?: 0.0
            dbgPeriods[c] = results[c]?.periodS ?: 0.0
        }

        val chosen = chooseChannel(results, now) ?: return emptyList()
        if (!confirmed && (chosen != lastAnalysedChannel || flippedChosen)) {
            // A better channel was found while looking for a set: rescan the whole window on it so the
            // first reps (seen on the old channel) are not lost.
            candidates.clear()
            lastPeakT = barrierT
        }
        lastAnalysedChannel = chosen
        val res = results[chosen]!!
        val periodS = when {
            confirmed && templatePeriodS > 0 -> templatePeriodS
            res.score >= 0.3 && res.periodS > 0 -> res.periodS
            else -> p.defaultPeriodSeconds
        }
        dbgPeriod = periodS
        val walking = detectWalking()
        dbgWalking = walking

        val x = res.projected
        val refAmp = if (confirmed && templateAmp > 0) templateAmp
        else SignalMath.percentile(x, 0.95) - SignalMath.percentile(x, 0.05)
        val frac = if (confirmed) p.prominenceFractionCounting else p.prominenceFractionIdle
        val threshold = max(floorFor(chosen), frac * refAmp)
        dbgThreshold = threshold
        dbgSignal = x

        val h = max(3, (0.3 * periodS * fs).roundToInt())
        val span = max(h, (1.2 * periodS * fs).roundToInt())
        val minSpacing = max(0.35, p.minSpacingFraction * periodS).secondsToNanos()

        // Drops of an earlier candidate re-measured on the current window: (smaller, larger) side. A peak
        // is accepted as soon as its right side has dropped enough, so the prominence stored with it is
        // often partial; set confirmation compares these complete values instead.
        val dropsAt = { t: Long ->
            val k = times.binarySearch(t)
            if (k < 0) null else {
                var left = x[k]; var right = x[k]
                for (j in max(0, k - span)..k) if (x[j] < left) left = x[j]
                for (j in k..minOf(n - 1, k + span)) if (x[j] < right) right = x[j]
                minOf(x[k] - left, x[k] - right) to maxOf(x[k] - left, x[k] - right)
            }
        }
        val out = ArrayList<RepEvent>()
        for (i in 1 until n - 1) {
            if (times[i] <= lastPeakT + minSpacing) continue
            if (!(x[i] > x[i - 1] && x[i] >= x[i + 1])) continue
            val a = max(0, i - h); val b = minOf(n - 1, i + h)
            var isMax = true
            for (j in a..b) if (x[j] > x[i]) { isMax = false; break }
            if (!isMax) continue
            var leftMin = x[i]
            for (j in max(0, i - span)..i) if (x[j] < leftMin) leftMin = x[j]
            var rightMin = x[i]
            for (j in i..minOf(n - 1, i + span)) if (x[j] < rightMin) rightMin = x[j]
            val prom = minOf(x[i] - leftMin, x[i] - rightMin)
            if (prom < threshold) continue
            lastPeakT = times[i]
            val swing = maxOf(x[i] - leftMin, x[i] - rightMin)
            val ev = handlePeak(Peak(times[i], prom, chosen, swing), res.score, periodS, walking, now, dropsAt)
            if (ev != null) out += ev
        }
        return out
    }

    /** Smoothed 1-D channel → its autocorrelation period and score. */
    private fun periodicityOf(c: Int, x: DoubleArray): ChannelResult {
        val std = SignalMath.std(x)
        if (std < floorFor(c) * 0.25) return ChannelResult(x, 0.0, 0.0, std)
        // Autocorrelation at half rate is plenty for 0.2–1.7 Hz movements.
        val dec = DoubleArray(x.size / 2) { x[it * 2] }
        val minLag = max(1, (p.minPeriodSeconds * fs / 2).roundToInt())
        val maxLag = minOf((p.maxPeriodSeconds * fs / 2).roundToInt(), (dec.size * 0.6).toInt())
        val per = SignalMath.periodicity(dec, minLag, maxLag)
        val periodS = per.lagSamples * 2 / fs
        return ChannelResult(x, per.score, periodS, std, dec, per.lagSamples, per.lagSamples > 0 && isLobed(c, x, periodS))
    }

    /**
     * Two lobes per rep with a correct period. When the two lobes differ (e.g. a slow eccentric and a
     * fast concentric), the autocorrelation still finds the full period T, but the peak picker would
     * accept both lobes, about T/2 apart. Peaks are picked over the whole window with the same rules
     * as the detector (maximum within ±0.3·T, prominence ≥ idle fraction of the 5–95 % range); if their
     * median spacing is below [MotionParams.minIntervalToPeriod]·T the channel is lobed.
     */
    private fun isLobed(c: Int, x: DoubleArray, periodS: Double): Boolean {
        val n = x.size
        val h = max(3, (0.3 * periodS * fs).roundToInt())
        val span = max(h, (1.2 * periodS * fs).roundToInt())
        val thr = max(floorFor(c), p.prominenceFractionIdle * (SignalMath.percentile(x, 0.95) - SignalMath.percentile(x, 0.05)))
        val peaks = ArrayList<Int>()
        for (i in 1 until n - 1) {
            if (!(x[i] > x[i - 1] && x[i] >= x[i + 1])) continue
            var isMax = true
            for (j in max(0, i - h)..minOf(n - 1, i + h)) if (x[j] > x[i]) { isMax = false; break }
            if (!isMax) continue
            var leftMin = x[i]
            for (j in max(0, i - span)..i) if (x[j] < leftMin) leftMin = x[j]
            var rightMin = x[i]
            for (j in i..minOf(n - 1, i + span)) if (x[j] < rightMin) rightMin = x[j]
            if (minOf(x[i] - leftMin, x[i] - rightMin) >= thr) peaks += i
        }
        if (peaks.size < 3) return false
        val spacing = SignalMath.median(peaks.zipWithNext { a, b -> (b - a) / fs })
        return spacing < p.minIntervalToPeriod * periodS
    }

    /**
     * Half-period trap. A channel can show two similar events per rep: in a bench press the forearm
     * leans the same way on the way up and on the way down, so its angle (TILT) and rate (GYRO) repeat
     * every half rep, the autocorrelation locks onto T/2 and both phases would be counted. Channel [b]
     * with period P is flagged as such a harmonic when another moving channel [k] is inverted after P
     * (autocorrelation ≤ [MotionParams.harmonicMaxHalfCorrelation]) and repeats after 2P (≥
     * [MotionParams.minPeriodicityScore]): what [b] sees as two cycles are then the two opposite halves
     * (up and down) of one cycle of [k]. [k]'s own period does not need to be in range for this test.
     */
    private fun harmonics(results: Array<ChannelResult?>): BooleanArray {
        val out = BooleanArray(CHANNELS)
        for (b in 0 until CHANNELS) {
            val rb = results[b] ?: continue
            if (rb.score <= 0.0 || rb.lag <= 0) continue
            for (k in 0 until CHANNELS) {
                if (k == b) continue
                val rk = results[k] ?: continue
                if (rk.dec.isEmpty() || 2 * rb.lag >= rk.dec.size * 3 / 4) continue
                if (SignalMath.autocorrelation(rk.dec, rb.lag) > p.harmonicMaxHalfCorrelation) continue
                if (SignalMath.autocorrelation(rk.dec, 2 * rb.lag) < p.minPeriodicityScore) continue
                out[b] = true
                break
            }
        }
        return out
    }

    private fun chooseChannel(results: Array<ChannelResult?>, now: Long): Int? {
        if (confirmed && templateChannel >= 0 && results[templateChannel] != null) {
            currentChannel = templateChannel
            return templateChannel
        }
        val harmonic = harmonics(results)
        dbgHarmonic = harmonic.copyOf()
        for (c in 0 until CHANNELS) {
            dbgLobed[c] = results[c]?.lobed == true || now < lobedUntil[c]
            if (dbgLobed[c]) harmonic[c] = true
        }
        var best = -1
        for (c in 0 until CHANNELS) {
            val r = results[c] ?: continue
            if (harmonic[c]) continue
            if (best < 0 || r.score > results[best]!!.score) best = c
        }
        if (best < 0) {
            // Every channel is a harmonic or lobed: fall back to the best score.
            for (c in 0 until CHANNELS) {
                val r = results[c] ?: continue
                if (best < 0 || r.score > results[best]!!.score) best = c
            }
        }
        if (best < 0) return null
        val cur = currentChannel
        if (cur >= 0 && results[cur] != null && !harmonic[cur] &&
            results[cur]!!.score + p.channelSwitchMargin >= results[best]!!.score) {
            return cur
        }
        currentChannel = best
        return best
    }

    /**
     * Walking signature: periodic magnitude bumps at step rate (0.3–0.8 s) with sharp heel-strike
     * impacts. Rep movements are smooth, so their high-frequency content is small.
     */
    private fun detectWalking(): Boolean {
        val all = chrono(amagBuf)
        val len = minOf(all.size, (4.0 * fs).toInt())
        if (len < (2.0 * fs).toInt()) return false
        val a = all.copyOfRange(all.size - len, all.size)
        if (!impactLike(a)) return false
        val slow = SignalMath.movingAverage(a, fs.toInt())
        val step = SignalMath.movingAverage(DoubleArray(len) { a[it] - slow[it] }, 3)
        val per = SignalMath.periodicity(
            step,
            max(1, (p.walkStepMinSeconds * fs).roundToInt()),
            (p.walkStepMaxSeconds * fs).roundToInt(),
        )
        return per.score >= p.walkMinStepScore
    }

    /**
     * True when |a| from [fromT] to now carries sharp impacts (heel strikes, bumps): high-frequency
     * energy that is large both in absolute terms and relative to the smooth movement band.
     */
    private fun impactsSince(fromT: Long): Boolean {
        val times = chronoTimes()
        val all = chrono(amagBuf)
        val start = times.indexOfFirst { it >= fromT }.let { if (it < 0) 0 else it }
        if (all.size - start < 10) return false
        return impactLike(all.copyOfRange(start, all.size))
    }

    private fun impactLike(a: DoubleArray): Boolean {
        val smooth = SignalMath.movingAverage(a, max(3, (0.14 * fs).roundToInt()))
        val slow = SignalMath.movingAverage(a, fs.roundToInt())
        val hf = SignalMath.std(DoubleArray(a.size) { a[it] - smooth[it] })
        val band = SignalMath.std(DoubleArray(a.size) { smooth[it] - slow[it] })
        return hf >= p.walkMinImpactStd && hf / (band + 0.3) >= p.walkMinImpactRatio
    }

    private fun handlePeak(pk: Peak, score: Double, periodS: Double, walking: Boolean, now: Long,
                           dropsAt: (Long) -> Pair<Double, Double>?): RepEvent? {
        if (walking) {
            candidates.clear(); pendingResume = null
            return reject("walking")
        }
        if (confirmed) {
            if (pk.swing > p.maxAmplitudeFactorCounting * templateAmp) return reject("too large")
            val periodN = templatePeriodS.secondsToNanos()
            val pending = pendingResume
            if (pending != null) {
                val ip = pk.tNanos - pending.tNanos
                return if (ip >= periodN / 2 && ip <= (periodN * 1.6).toLong()) {
                    pendingResume = null
                    lastRepT = pk.tNanos
                    adaptTemplate(ip, pk.swing)
                    RepEvent(listOf(pending.tNanos, pk.tNanos), now)
                } else {
                    pendingResume = pk
                    null
                }
            }
            val interval = pk.tNanos - lastRepT
            if (interval > (p.resumeGapFactor * periodN).toLong()) {
                // Long gap: could be equipment handling. Count only if a consistent follower arrives.
                pendingResume = pk
                return null
            }
            lastRepT = pk.tNanos
            adaptTemplate(interval, pk.swing)
            return RepEvent(listOf(pk.tNanos), now)
        }

        // Confirming a new set.
        if (candidates.isNotEmpty()) {
            val last = candidates.last()
            if (pk.tNanos - last.tNanos > p.maxPeriodSeconds.secondsToNanos() || last.channel != pk.channel) candidates.clear()
        }
        candidates += pk
        while (candidates.size > 8) candidates.removeAt(0)

        val strict = phase == DetectorPhase.IDLE_STRICT
        val needed = if (strict && !priorMatches()) p.confirmCyclesStrict else p.confirmCycles
        val minScore = if (strict) p.minPeriodicityScoreStrict else p.minPeriodicityScore
        if (candidates.size < needed) return null
        val group = candidates.takeLast(needed)
        val intervals = group.zipWithNext { a, b -> (b.tNanos - a.tNanos) / 1e9 }
        if (intervals.any { it < p.minPeriodSeconds || it > p.maxPeriodSeconds }) return reject("interval range")
        if (intervals.max() / intervals.min() > p.maxIntervalRatio) return reject("interval ratio")
        // The candidates must repeat at the channel's own period. Two peaks per autocorrelation period
        // means the channel has two lobes per rep (e.g. one per phase): the set would be counted double.
        if (score >= 0.3 && SignalMath.median(intervals) < p.minIntervalToPeriod * periodS) {
            lobedUntil[pk.channel] = now + p.windowSeconds.secondsToNanos()
            candidates.clear()
            return reject("two per period")
        }
        // Amplitude consistency on the complete peak-to-trough swing (fair to the first rep of a movement
        // that starts from rest, whose rise from the rest level is only half a swing) ...
        val drops = group.map { dropsAt(it.tNanos) ?: (it.prominence to it.swing) }
        val swings = drops.map { it.second }
        if (swings.max() / swings.min() > p.maxAmplitudeRatio) return reject("amplitude ratio")
        // ... and every earlier candidate must be a real two-sided peak, not the rest level just before a
        // drop (the newest one passed the acceptance threshold and its right side is still developing).
        val medSwing = SignalMath.median(swings)
        if (drops.dropLast(1).any { it.first < p.minTwoSidedness * medSwing }) return reject("one-sided")
        if (score < minScore) return reject("score")
        // Walking onset can look like 3 swings before the walking detector has enough history:
        // reps are smooth, so sharp impacts anywhere in the candidate span veto the set.
        if (impactsSince(group.first().tNanos - 300_000_000L)) return reject("impacts")

        confirmed = true
        templatePeriodS = SignalMath.median(intervals)
        templateAmp = medSwing
        templateChannel = pk.channel
        lastRepT = group.last().tNanos
        candidates.clear()
        return RepEvent(group.map { it.tNanos }, now)
    }

    private fun priorMatches(): Boolean {
        if (priorChannel < 0 || candidates.size < 3) return false
        val group = candidates.takeLast(3)
        if (group.any { it.channel != priorChannel }) return false
        val med = SignalMath.median(group.zipWithNext { a, b -> (b.tNanos - a.tNanos) / 1e9 })
        val amp = SignalMath.median(group.map { it.swing })
        return med in (0.6 * priorPeriodS)..(1.6 * priorPeriodS) && amp in (0.5 * priorAmp)..(2.0 * priorAmp)
    }

    private fun adaptTemplate(intervalNanos: Long, swing: Double) {
        val a = p.templateAdaptation
        val intervalS = intervalNanos / 1e9
        // Only plausible single-rep intervals adapt the period, so the template can never slide to the
        // half period (a second lobe) or the double period (a missed rep).
        if (intervalS in (p.minIntervalToPeriod * templatePeriodS)..(templatePeriodS / p.minIntervalToPeriod)) {
            templatePeriodS += a * (intervalS - templatePeriodS)
        }
        templateAmp += a * (swing - templateAmp)
    }

    override fun setPhase(phase: DetectorPhase) {
        if (phase != DetectorPhase.IN_SET && this.phase == DetectorPhase.IN_SET) endSet()
        this.phase = phase
    }

    private fun endSet() {
        if (confirmed) {
            priorPeriodS = templatePeriodS; priorAmp = templateAmp; priorChannel = templateChannel
        }
        confirmed = false
        templateChannel = -1
        candidates.clear()
        pendingResume = null
        barrierT = maxOf(barrierT, lastPeakT)
    }

    override fun suppressUntil(tNanos: Long) {
        // Vibration is far above the rep band and is removed by smoothing; nothing to do.
    }

    override fun reset() {
        resampler.reset(); gravity.reset()
        head = 0; count = 0; framesSinceAnalysis = 0
        lastFrameT = Long.MIN_VALUE
        axes.fill(null); currentChannel = -1
        confirmed = false; templateChannel = -1
        candidates.clear(); pendingResume = null
        lastPeakT = Long.MIN_VALUE; lastRepT = Long.MIN_VALUE
        barrierT = Long.MIN_VALUE; lastAnalysedChannel = -1
        lobedUntil.fill(Long.MIN_VALUE)
    }

    override fun debugInfo(): Map<String, String> = linkedMapOf(
        "channel" to (CHANNEL_NAMES.getOrNull(currentChannel) ?: "-"),
        "scores" to dbgScores.joinToString("/") { "%.2f".format(it) },
        "periods" to dbgPeriods.joinToString("/") { "%.1f".format(it) },
        "harmonic" to CHANNEL_NAMES.filterIndexed { i, _ -> dbgHarmonic[i] }.joinToString(",").ifEmpty { "-" },
        "lobed" to CHANNEL_NAMES.filterIndexed { i, _ -> dbgLobed[i] }.joinToString(",").ifEmpty { "-" },
        "period" to "%.2fs".format(dbgPeriod),
        "thr" to "%.3f".format(dbgThreshold),
        "walking" to dbgWalking.toString(),
        "confirmed" to confirmed.toString(),
        "template" to if (confirmed) "%.2fs/%.3f".format(templatePeriodS, templateAmp) else "-",
        "candidates" to candidates.size.toString(),
        "rejected" to "$dbgRejected ($dbgReject)",
    )
}
