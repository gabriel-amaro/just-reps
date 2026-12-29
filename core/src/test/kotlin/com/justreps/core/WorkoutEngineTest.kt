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

    /** Time of the automatic end of the (first) set, from the engine log. */
    private fun restStartedAtSeconds(r: com.justreps.core.replay.ReplayResult): Double =
        r.log.first { it.kind == "STATE" && it.detail.endsWith("-> REST") }.tNanos / 1e9

    @Test fun tapTargetEndsTheSetSoonAfterTheLastRep() {
        val s = Synth(230).still(2.0).taps(12, 1.5, 12.0).still(20.0)
        val lastTap = s.repTruth.last()
        val off = SessionReplayer.replay(s.build(), CountMode.TAP, restMs = 60_000)
        val on = SessionReplayer.replay(s.build(), CountMode.TAP, restMs = 60_000, targetReps = 12)
        assertEquals(listOf(12), off.sets.map { it.reps })
        assertEquals(listOf(12), on.sets.map { it.reps })
        // Grace = max(2 s, 1.5 × 1.5 s) = 2.25 s instead of the 5 s inactivity timeout.
        assertEquals(lastTap + 2.25, restStartedAtSeconds(on), 0.3)
        assertEquals(lastTap + 5.0, restStartedAtSeconds(off), 0.3)
        // Rest is still anchored to the last rep in both cases.
        assertEquals(on.finalState.completedSets[0].endNanos, off.finalState.completedSets[0].endNanos)
    }

    @Test fun repsPastTheTargetStayInTheSameSet() {
        val tap = Synth(231).still(2.0).taps(12, 1.5, 12.0).still(15.0)
        assertEquals(listOf(12), SessionReplayer.replay(tap.build(), CountMode.TAP, targetReps = 8).sets.map { it.reps })
        val motion = Synth(232).still(3.0).rotationReps(10, 2.0).still(10.0)
        assertEquals(listOf(10), SessionReplayer.replay(motion.build(), CountMode.MOTION, targetReps = 7).sets.map { it.reps })
    }

    @Test fun motionTargetEndsTheSetEarly() {
        val s = Synth(233).still(3.0).rotationReps(8, 2.0).still(20.0)
        val off = SessionReplayer.replay(s.build(), CountMode.MOTION)
        val on = SessionReplayer.replay(s.build(), CountMode.MOTION, targetReps = 8)
        assertEquals(listOf(8), on.sets.map { it.reps })
        assertEquals(off.sets.map { it.reps }, on.sets.map { it.reps })
        // Without a target, rest starts at last rep + end timeout (5 s at this tempo). With one, it starts
        // a grace (3 s here) after the target rep is *detected*; Motion reports a rep ~0.6 s after the
        // movement (it waits for the full swing), so the gain is ~1.3 s, not the full 2 s.
        assertTrue(restStartedAtSeconds(on) < restStartedAtSeconds(off) - 1.0)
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
