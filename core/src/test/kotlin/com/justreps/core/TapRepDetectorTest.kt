package com.justreps.core

import com.justreps.core.model.ImuSample
import com.justreps.core.model.TapSensitivity
import com.justreps.core.params.TapParams
import com.justreps.core.tap.TapCalibrator
import com.justreps.core.tap.TapRepDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TapRepDetectorTest {

    private fun count(samples: List<ImuSample>, detector: TapRepDetector = TapRepDetector(TapParams())): Int =
        samples.sumOf { s -> detector.onSample(s).sumOf { it.repTimesNanos.size } }

    @Test fun countsLightTapsExactly() {
        val s = Synth(1).still(2.0).taps(12, intervalS = 1.6, peak = 12.0).still(2.0)
        assertEquals(12, count(s.build()))
    }

    @Test fun countsFastTaps() {
        val s = Synth(2).still(1.0).taps(10, intervalS = 0.7, peak = 12.0).still(1.0)
        assertEquals(10, count(s.build()))
    }

    @Test fun tapTimestampsMatchTruth() {
        val s = Synth(3).still(1.0).taps(5, 1.5, 12.0)
        val d = TapRepDetector(TapParams())
        val times = s.build().flatMap { d.onSample(it) }.flatMap { it.repTimesNanos }.map { it / 1e9 }
        assertEquals(5, times.size)
        times.zip(s.repTruth).forEach { (got, want) -> assertEquals(want, got, 0.03) }
    }

    @Test fun doubleBounceCountsOnce() {
        val s = Synth(4).still(1.0).taps(6, 1.5, peak = 12.0, doubleBounceMs = 70.0)
        assertEquals(6, count(s.build()))
    }

    @Test fun ignoresArmSwingsWalkingAndStillness() {
        assertEquals(0, count(Synth(5).still(10.0).build()))
        assertEquals(0, count(Synth(6).armSwings(15, periodS = 0.9).build()))
        assertEquals(0, count(Synth(7).walking(20.0).build()))
    }

    @Test fun sensitivityChangesWhatCounts() {
        val soft = Synth(8).still(1.0).taps(6, 1.5, peak = 7.2).build()
        assertEquals(0, count(soft, TapRepDetector(TapParams(), TapSensitivity.LOW)))
        assertEquals(6, count(soft, TapRepDetector(TapParams(), TapSensitivity.HIGH)))
    }

    @Test fun suppressionMasksOwnVibration() {
        val samples = Synth(9).still(1.0).taps(3, 1.5, 12.0).build()
        val d = TapRepDetector(TapParams())
        d.suppressUntil(Long.MAX_VALUE)
        assertEquals(0, count(samples, d))
    }

    @Test fun calibrationLearnsAClampedThreshold() {
        val params = TapParams()
        val c = TapCalibrator(params)
        Synth(10).still(1.0).taps(5, 1.5, peak = 9.0).still(0.5).build().forEach { c.onSample(it) }
        assertEquals(5, c.tapsRecorded)
        val result = c.result()
        assertNotNull(result)
        assertTrue(result!!.peakThreshold in params.calibrationMinThreshold..params.calibrationMaxThreshold)
        assertTrue(result.peakThreshold < 9.0)
        // The calibrated detector picks up taps of that strength.
        val d = TapRepDetector(params, TapSensitivity.MEDIUM, result)
        assertEquals(4, count(Synth(11).still(1.0).taps(4, 1.5, peak = 8.0).build(), d))
    }

    @Test fun calibrationNeedsThreeTaps() {
        val c = TapCalibrator(TapParams())
        Synth(12).still(1.0).taps(2, 1.5, 10.0).build().forEach { c.onSample(it) }
        assertEquals(null, c.result())
    }
}
