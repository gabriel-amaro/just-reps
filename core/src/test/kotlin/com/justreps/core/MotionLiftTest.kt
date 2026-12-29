package com.justreps.core

import com.justreps.core.detect.DetectorPhase
import com.justreps.core.model.CountMode
import com.justreps.core.model.ImuSample
import com.justreps.core.model.SensorType
import com.justreps.core.motion.MotionRepDetector
import com.justreps.core.params.DetectorParams
import com.justreps.core.params.MotionParams
import com.justreps.core.replay.SessionReplayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/**
 * Loaded lifts seen from the wrist (Synth.liftReps): each rep must be counted once, at one consistent
 * phase, whatever the tempo, range of motion, watch orientation and wrist.
 *
 * The field bug this guards against: on a bench press the forearm leans the same way on the way up and
 * on the way down, so orientation channels repeat every half rep and both phases were counted.
 */
class MotionLiftTest {

    private class SetCase(val samples: List<ImuSample>, val reps: Int, val truth: List<Double>, val concentricS: Double, val label: String)

    private fun build(seed: Int, reps: Int, noGyro: Boolean, label: String, lift: (Synth, Random) -> Synth.Lift): SetCase {
        val r = Random(seed)
        val s = Synth(seed)
        s.base = Synth.randomOrientation(seed + 7919)
        val l = lift(s, r)
        s.still(3.0).liftReps(reps, l).still(12.0)
        var samples = s.build()
        if (noGyro) samples = samples.filter { it.type == SensorType.ACCEL }
        return SetCase(samples, reps, s.repTruth.toList(), l.concentricS, "$label seed=$seed gyro=${!noGyro}")
    }

    private fun benchCase(seed: Int): SetCase {
        val r0 = Random(seed * 31 + 5)
        val reps = r0.nextInt(6, 13)
        return build(seed, reps, noGyro = seed % 4 == 3, label = "bench") { s, r ->
            s.benchLift(r, leftWrist = seed % 2 == 1,
                concentricS = r.nextDouble(0.7, 1.5), eccentricS = r.nextDouble(0.8, 2.5), romM = r.nextDouble(0.35, 0.6),
                topPauseS = r.nextDouble(0.0, 0.8), bottomPauseS = r.nextDouble(0.0, 0.6),
                stickingDip = if (seed % 3 == 0) 0.3 else 0.0)
        }
    }

    private fun replayCount(c: SetCase, params: MotionParams = MotionParams()): Int =
        SessionReplayer.replay(c.samples, CountMode.MOTION, DetectorParams(motion = params)).totalReps

    /** Runs the detector directly; returns rep times (s) and the debug snapshot at the first event. */
    private fun detect(c: SetCase, params: MotionParams = MotionParams()): Pair<List<Double>, Map<String, String>> {
        val d = MotionRepDetector(params)
        d.setPhase(DetectorPhase.IDLE)
        val times = ArrayList<Double>()
        var info: Map<String, String> = emptyMap()
        for (s in c.samples) {
            val ev = d.onSample(s)
            if (ev.isNotEmpty()) {
                if (info.isEmpty()) info = d.debugInfo()
                ev.forEach { e -> e.repTimesNanos.forEach { times += it / 1e9 } }
                d.setPhase(DetectorPhase.IN_SET)
            }
        }
        return times to info
    }

    private data class Score(val expected: Int, val errors: Int, val exactSets: Int, val sets: Int, val misses: List<String>) {
        val accuracy get() = 1.0 - errors.toDouble() / expected
        override fun toString() = "accuracy=%.3f exact=%d/%d misses=%s".format(accuracy, exactSets, sets, misses)
    }

    private fun score(cases: List<SetCase>, params: MotionParams = MotionParams()): Score {
        var expected = 0; var errors = 0; var exact = 0
        val misses = ArrayList<String>()
        for (c in cases) {
            val got = replayCount(c, params)
            expected += c.reps
            errors += abs(got - c.reps)
            if (got == c.reps) exact++ else misses += "${c.label} reps=${c.reps} got=$got"
        }
        return Score(expected, errors, exact, cases.size, misses)
    }

    /**
     * Bench press over concentric 0.7–1.5 s, eccentric 0.8–2.5 s, pauses 0–0.8 s at lockout and 0–0.6 s
     * at the chest, ROM 0.35–0.6 m, sticking point in a third of the sets, random watch orientation,
     * both wrists, a quarter without gyroscope. Threshold: rep accuracy ≥ 0.97 and ≥ 90 % of sets exact
     * (before the fix: about 1.3 counts per rep on this model, i.e. accuracy ≈ 0.7).
     */
    @Test fun benchPressCountsOncePerRep() {
        val result = score((0 until 40).map { benchCase(6000 + it) })
        println("Bench press: $result")
        assertTrue("bench $result", result.accuracy >= 0.97)
        assertTrue("bench $result", result.exactSets >= 36)
    }

    /**
     * The count happens on the way up: each rep timestamp lies within the concentric phase of a true rep
     * (truth = end of the concentric), never in the eccentric. At least 90 % of reps.
     */
    @Test fun benchPressIsCountedOnTheWayUp() {
        var total = 0; var onConcentric = 0
        val bad = ArrayList<String>()
        for (i in 0 until 16) {
            val c = benchCase(6100 + i)
            val (times, _) = detect(c)
            for (t in times) {
                total++
                val nearestEnd = c.truth.filter { it >= t - 0.4 }.minOrNull() ?: continue
                val offset = t - nearestEnd
                // Concentric jitter is ±10 %; allow smoothing delay after the top.
                if (offset >= -(1.15 * c.concentricS + 0.15) && offset <= 0.35) onConcentric++ else bad += "${c.label} offset=%.2f".format(offset)
            }
        }
        val fraction = onConcentric.toDouble() / total
        println("Bench reps on the concentric: %.3f (%d/%d) %s".format(fraction, onConcentric, total, bad.take(5)))
        assertTrue("fraction %.3f bad=$bad".format(fraction), fraction >= 0.9)
    }

    /**
     * Regression for the half-period trap: symmetric touch-and-go bench press (concentric ≈ eccentric, no
     * pauses) with a strong mid-range forearm lean. Gyro and tilt then repeat every half rep.
     */
    @Test fun halfPeriodTrapIsNotCountedTwice() {
        val cases = (0 until 6).map { i ->
            build(6200 + i, reps = 10, noGyro = false, label = "touch-and-go") { s, r ->
                s.benchLift(r, leftWrist = i % 2 == 1, concentricS = 0.85, eccentricS = 0.9, romM = r.nextDouble(0.35, 0.5),
                    topPauseS = 0.05, bottomPauseS = 0.0, midTiltRad = r.nextDouble(0.2, 0.35))
            }
        }
        // Without the safeguards the synthetic model reproduces the field bug: about two counts per rep.
        val unguarded = MotionParams(verticalChannel = false, harmonicMaxHalfCorrelation = -2.0, minIntervalToPeriod = 0.0)
        val before = cases.sumOf { replayCount(it, unguarded) }
        assertTrue("unguarded detector should double count, got $before for 60", before >= 96)
        for (c in cases) {
            val (times, info) = detect(c)
            assertEquals("${c.label} $info", c.reps, times.size)
            // The orientation channels were recognised as half-period channels and not used.
            val flagged = (info["harmonic"].orEmpty() + "," + info["lobed"].orEmpty()).split(",").toSet()
            assertTrue("${c.label} $info", "gyro" in flagged || "tilt" in flagged)
            assertTrue("${c.label} $info", info["channel"] !in flagged)
        }
    }

    /**
     * Thresholds (original detector in brackets): shoulder press ≥ 0.95 [0.96], bent-over row ≥ 0.95
     * [0.88], seated cable row ≥ 0.9 [0.90]. Remaining misses are pre-existing: the first rep of a lift
     * that starts from rest is sometimes not credited, and the cable row (almost no vertical motion,
     * small wrist rotation) can lock onto a gyro channel whose swing sits at the absolute gyro floor.
     */
    @Test fun shoulderPressAndRowsCountOncePerRep() {
        val kinds = listOf<Triple<String, Double, (Synth, Random, Boolean) -> Synth.Lift>>(
            Triple("shoulderPress", 0.95) { s, r, left -> s.shoulderPressLift(r, left) },
            Triple("bentOverRow", 0.95) { s, r, left -> s.bentOverRowLift(r, left) },
            Triple("cableRow", 0.9) { s, r, left -> s.cableRowLift(r, left) },
        )
        for ((k, kind) in kinds.withIndex()) {
            val cases = (0 until 12).map { i ->
                val seed = 6300 + 100 * k + i
                build(seed, reps = Random(seed).nextInt(6, 13), noGyro = i % 4 == 3, label = kind.first) { s, r -> kind.third(s, r, i % 2 == 1) }
            }
            val result = score(cases)
            println("${kind.first}: $result")
            assertTrue("${kind.first} $result", result.accuracy >= kind.second)
        }
    }

    /**
     * Curls (rotation that is monotonic in the lift) keep counting once per rep with a moving wrist.
     * Threshold ≥ 0.95 (original detector: 0.98; misses are a first rep after rest, never doubles).
     */
    @Test fun curlsWithMovingWristCountOncePerRep() {
        val cases = (0 until 12).map { i ->
            val seed = 6600 + i
            build(seed, reps = Random(seed).nextInt(6, 13), noGyro = i % 4 == 3, label = "curl") { s, r -> s.curlLift(r, i % 2 == 1) }
        }
        val result = score(cases)
        println("Curls with moving wrist: $result")
        assertTrue("curl $result", result.accuracy >= 0.95)
        assertTrue("curl $result", result.misses.none { it.substringAfterLast("got=").toInt() > it.substringAfter("reps=").substringBefore(" ").toInt() })
    }
}
