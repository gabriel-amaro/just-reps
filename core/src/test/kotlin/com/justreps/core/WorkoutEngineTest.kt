package com.justreps.core

import com.justreps.core.model.CountMode
import com.justreps.core.params.DetectorParams
import com.justreps.core.replay.Recording
import com.justreps.core.replay.RecordedEvent
import com.justreps.core.replay.SensorCsv
import com.justreps.core.replay.SessionReplayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader
import java.io.StringWriter

/** End-to-end: synthetic workouts through detector + state machine, as the watch would run them. */
class WorkoutEngineTest {

    @Test fun motionWorkoutWithWalkingAndAdjustmentDuringRest() {
        val s = Synth(200)
            .still(3.0).rotationReps(10, 2.0).still(8.0)
            .walking(20.0).isolatedMove().still(10.0)
            .rotationReps(8, 2.0).still(8.0)
            .translationReps(6, 2.4).still(3.0)
        val result = SessionReplayer.replay(s.build(), CountMode.MOTION, restMs = 60_000)
        assertEquals(listOf(10, 8, 6), result.sets.map { it.reps })
    }

    @Test fun motionRestIsAnchoredToLastRep() {
        val s = Synth(201).still(3.0).rotationReps(6, 2.0).still(20.0)
        val result = SessionReplayer.replay(s.build(), CountMode.MOTION, restMs = 30_000)
        val set = result.sets.single()
        val lastRepTruth = s.repTruth.last()
        // The rep instant may sit anywhere in the cycle (top or mid-lowering): allow 0.35 × period.
        assertEquals(lastRepTruth, set.endNanos / 1e9, 0.7)
    }

    @Test fun tapWorkoutWithAccidentalTapDuringRest() {
        val s = Synth(210)
            .still(2.0).taps(12, 1.5, 12.0).still(15.0)
            .taps(1, 1.5, 12.0).still(15.0) // accidental
            .taps(10, 1.8, 11.0).still(8.0)
        val result = SessionReplayer.replay(s.build(), CountMode.TAP, restMs = 90_000)
        assertEquals(listOf(12, 10), result.sets.map { it.reps })
    }

    @Test fun replayIsDeterministicAndCsvRoundTrips() {
        val samples = Synth(220).still(2.0).rotationReps(8, 1.8).still(8.0).build()
        val w = StringWriter()
        SensorCsv.writeHeader(w, mapOf("mode" to "MOTION", "groundTruthReps" to "8"))
        samples.forEach { SensorCsv.writeSample(w, it) }
        SensorCsv.writeEvent(w, RecordedEvent(samples.last().tNanos, "MARK, end"))
        val rec: Recording = SensorCsv.read(StringReader(w.toString()).buffered())
        assertEquals(samples.size, rec.samples.size)
        assertEquals(listOf(8), rec.groundTruthSets)
        assertEquals(1, rec.events.size)
        assertEquals(samples[10].x, rec.samples[10].x, 1e-4f)

        val a = SessionReplayer.replay(rec, DetectorParams())
        val b = SessionReplayer.replay(rec, DetectorParams())
        assertEquals(a.repTimes, b.repTimes)
        assertEquals(8, a.totalReps)
        assertEquals(1.0, a.accuracyAgainst(rec.groundTruthSets)!!, 1e-9)
    }

    @Test fun paramsJsonRoundTripsAndIgnoresUnknownKeys() {
        val p = DetectorParams()
        val json = p.toJson()
        assertEquals(p, DetectorParams.fromJson(json))
        val partial = DetectorParams.fromJson("""{"tap":{"peakThreshold":5.5},"future":1}""")
        assertEquals(5.5, partial.tap.peakThreshold, 1e-9)
        assertTrue(partial.motion == p.motion)
    }
}
