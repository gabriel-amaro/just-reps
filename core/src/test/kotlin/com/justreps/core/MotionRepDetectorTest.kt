package com.justreps.core

import com.justreps.core.detect.DetectorPhase
import com.justreps.core.detect.RepEvent
import com.justreps.core.model.ImuSample
import com.justreps.core.model.SensorType
import com.justreps.core.motion.MotionRepDetector
import com.justreps.core.params.MotionParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MotionRepDetectorTest {

    private fun run(samples: List<ImuSample>, phase: DetectorPhase = DetectorPhase.IDLE, inSetAfterConfirm: Boolean = true): List<RepEvent> {
        val d = MotionRepDetector(MotionParams())
        d.setPhase(phase)
        val out = ArrayList<RepEvent>()
        for (s in samples) {
            val ev = d.onSample(s)
            if (ev.isNotEmpty()) {
                out += ev
                if (inSetAfterConfirm) d.setPhase(DetectorPhase.IN_SET)
            }
        }
        return out
    }

    private fun total(events: List<RepEvent>) = events.sumOf { it.repTimesNanos.size }

    private fun assertCount(expected: Int, events: List<RepEvent>, tolerance: Int = 0, label: String = "") {
        val got = total(events)
        assertTrue("$label expected $expected±$tolerance reps, got $got", abs(got - expected) <= tolerance)
    }

    @Test fun curlsAtDifferentSpeeds() {
        for ((i, period) in listOf(1.2, 2.0, 3.0, 4.0).withIndex()) {
            val s = Synth(20 + i).still(3.0).rotationReps(10, period).still(3.0)
            assertCount(10, run(s.build()), label = "period $period")
        }
    }

    @Test fun firstRepsAreCreditedRetroactively() {
        val s = Synth(30).still(3.0).rotationReps(8, 2.0).still(2.0)
        val events = run(s.build())
        assertEquals(3, events.first().repTimesNanos.size)
        // Retroactive timestamps are real rep moments (within a fraction of a cycle), before detection.
        val first = events.first()
        assertTrue(first.repTimesNanos.all { it < first.detectedAtNanos })
        events.flatMap { it.repTimesNanos }.zip(s.repTruth).forEach { (got, want) -> assertEquals(want, got / 1e9, 0.35 * 2.0) }
    }

    @Test fun anyOrientationAndEitherWrist() {
        for (seed in 0 until 6) {
            val s = Synth(40 + seed)
            s.base = Synth.randomOrientation(seed)
            val axis = if (seed % 2 == 0) doubleArrayOf(0.0, 1.0, 0.0) else doubleArrayOf(0.0, -1.0, 0.3) // mirrored wrist
            s.still(3.0).rotationReps(10, 1.8, axisDevice = axis).still(3.0)
            assertCount(10, run(s.build()), label = "orientation $seed")
        }
    }

    @Test fun amplitudesFromSmallToLarge() {
        for ((i, amp) in listOf(0.5, 1.0, 2.2).withIndex()) {
            val s = Synth(50 + i).still(3.0).rotationReps(10, 2.0, amplitudeRad = amp).still(3.0)
            assertCount(10, run(s.build()), label = "amplitude $amp")
        }
    }

    @Test fun irregularRepsWithJitter() {
        val s = Synth(60).still(3.0).rotationReps(12, 2.0, periodJitter = 0.2, amplitudeJitter = 0.2).still(3.0)
        assertCount(12, run(s.build()), tolerance = 1)
    }

    @Test fun pressesWithoutRotation() {
        val s = Synth(70).still(3.0).translationReps(10, 2.2, distanceM = 0.4).still(3.0)
        assertCount(10, run(s.build()), label = "press")
        val dwell = Synth(71).still(3.0).translationReps(10, 2.5, distanceM = 0.35, dwellFraction = 0.3).still(3.0)
        assertCount(10, run(dwell.build()), label = "press with pause at bottom")
    }

    @Test fun worksWithoutGyroscope() {
        val samples = Synth(80).still(3.0).rotationReps(10, 2.0).still(3.0).build().filter { it.type == SensorType.ACCEL }
        assertCount(10, run(samples), tolerance = 1)
    }

    @Test fun worksAt50HzSensors() {
        val s = Synth(81, accelHz = 50.0, gyroHz = 50.0).still(3.0).rotationReps(10, 1.6).still(3.0)
        assertCount(10, run(s.build()))
    }

    @Test fun pauseInsideSetKeepsCounting() {
        val s = Synth(90).still(3.0).rotationReps(6, 2.0).still(3.5).rotationReps(5, 2.0).still(3.0)
        assertCount(11, run(s.build()), tolerance = 1)
    }

    @Test fun ignoresIsolatedMovesStillnessAndWalking() {
        assertCount(0, run(Synth(100).still(15.0).build()), label = "still")
        val iso = Synth(101).still(2.0).isolatedMove().still(6.0).isolatedMove(axisDevice = doubleArrayOf(0.0, 0.0, 1.0)).still(6.0).isolatedMove().still(3.0)
        assertCount(0, run(iso.build()), label = "isolated")
        assertCount(0, run(Synth(102).still(2.0).walking(30.0).still(2.0).build(), DetectorPhase.IDLE_STRICT), label = "walking")
        assertCount(0, run(Synth(103).still(2.0).walking(30.0, swingPeriodS = 1.3).still(2.0).build(), DetectorPhase.IDLE), label = "slow walking")
    }

    @Test fun strictModeNeedsMoreCyclesButStillCountsAll() {
        val s = Synth(110).still(3.0).rotationReps(8, 2.0).still(3.0)
        val events = run(s.build(), DetectorPhase.IDLE_STRICT)
        assertEquals(4, events.first().repTimesNanos.size)
        assertCount(8, events)
    }

    @Test fun twoShortRepsDoNotStartASet() {
        val s = Synth(120).still(3.0).rotationReps(2, 2.0).still(8.0)
        assertCount(0, run(s.build()))
    }
}
