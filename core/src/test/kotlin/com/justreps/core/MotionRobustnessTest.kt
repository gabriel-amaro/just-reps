package com.justreps.core

import com.justreps.core.model.CountMode
import com.justreps.core.replay.SessionReplayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/**
 * Randomised sweep over exercise type, speed, amplitude, orientation and irregularity.
 * This guards against tuning the detector to a few hand-picked cases. Synthetic data is not a
 * substitute for physical validation (docs/TEST_PROTOCOL.md).
 */
class MotionRobustnessTest {

    @Test fun randomSetsAreCountedAccurately() {
        var expected = 0
        var errors = 0
        val misses = ArrayList<String>()
        for (seed in 0 until 40) {
            val r = Random(1000 + seed)
            val s = Synth(1000 + seed)
            s.base = Synth.randomOrientation(seed)
            val reps = r.nextInt(6, 16)
            val period = r.nextDouble(1.1, 4.0)
            s.still(r.nextDouble(2.0, 4.0))
            if (r.nextBoolean()) {
                val axis = Synth.normalize(doubleArrayOf(r.nextDouble(-1.0, 1.0), r.nextDouble(-1.0, 1.0), r.nextDouble(-1.0, 1.0)))
                s.rotationReps(reps, period, amplitudeRad = r.nextDouble(0.6, 2.0), axisDevice = axis,
                    concentricFraction = r.nextDouble(0.35, 0.55), periodJitter = 0.15, amplitudeJitter = 0.15)
            } else {
                s.translationReps(reps, period, distanceM = r.nextDouble(0.25, 0.55),
                    directionWorld = doubleArrayOf(r.nextDouble(-0.3, 0.3), r.nextDouble(-0.3, 0.3), 1.0),
                    dwellFraction = r.nextDouble(0.0, 0.25), periodJitter = 0.15)
            }
            s.still(12.0)
            val got = SessionReplayer.replay(s.build(), CountMode.MOTION).totalReps
            expected += reps
            val err = abs(got - reps)
            errors += err
            if (err > 0) misses += "seed=$seed reps=$reps got=$got period=%.2f".format(period)
        }
        val accuracy = 1.0 - errors.toDouble() / expected
        println("Motion sweep accuracy: %.3f  misses=%s".format(accuracy, misses))
        assertTrue("accuracy %.3f misses=$misses".format(accuracy), accuracy >= 0.95)
    }

    @Test fun noFalseSetsDuringRestActivity() {
        var falseReps = 0
        for (seed in 0 until 10) {
            val r = Random(2000 + seed)
            val s = Synth(2000 + seed)
            s.base = Synth.randomOrientation(seed + 50)
            s.still(3.0)
            repeat(6) {
                when (r.nextInt(3)) {
                    0 -> s.walking(r.nextDouble(6.0, 15.0), swingPeriodS = r.nextDouble(0.95, 1.3))
                    1 -> s.isolatedMove(r.nextDouble(0.8, 2.0), r.nextDouble(0.5, 1.5),
                        doubleArrayOf(r.nextDouble(-1.0, 1.0), r.nextDouble(-1.0, 1.0), r.nextDouble(-1.0, 1.0)))
                    else -> s.still(r.nextDouble(2.0, 8.0))
                }
            }
            falseReps += SessionReplayer.replay(s.build(), CountMode.MOTION).totalReps
        }
        assertEquals(0, falseReps)
    }
}
