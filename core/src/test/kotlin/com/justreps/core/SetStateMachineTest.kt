package com.justreps.core

import com.justreps.core.model.CountMode
import com.justreps.core.model.NANOS_PER_MS
import com.justreps.core.params.SetParams
import com.justreps.core.session.RestTimer
import com.justreps.core.session.SessionEffect
import com.justreps.core.session.SessionInput
import com.justreps.core.session.SessionState
import com.justreps.core.session.SetPhase
import com.justreps.core.session.SetStateMachine
import com.justreps.core.session.WorkoutSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SetStateMachineTest {
    private val m = SetStateMachine(SetParams())
    private fun s(sec: Double) = (sec * 1e9).toLong()
    private fun state(mode: CountMode = CountMode.MOTION, restMs: Long = 60_000) = SessionState(mode, restMs, 0)

    private class Run(val m: SetStateMachine, var st: SessionState) {
        val effects = ArrayList<SessionEffect>()
        fun on(input: SessionInput, tSec: Double): Run {
            val t = m.reduce(st, input, (tSec * 1e9).toLong()); st = t.state; effects += t.effects; return this
        }
        fun reps(vararg tSec: Double) = on(SessionInput.Reps(tSec.map { (it * 1e9).toLong() }), tSec.last())
        fun tickUntil(fromSec: Double, toSec: Double, step: Double = 0.1): Run {
            var t = fromSec
            while (t <= toSec + 1e-9) { on(SessionInput.Tick, t); t += step }
            return this
        }
    }

    @Test fun firstRepStartsSetAndQuietEndsItAnchoredToLastRep() {
        val r = Run(m, state())
        r.reps(1.0, 3.0, 5.0)
        assertEquals(SetPhase.ACTIVE, r.st.phase)
        r.reps(7.0)
        r.tickUntil(7.0, 30.0)
        assertEquals(SetPhase.REST, r.st.phase)
        assertEquals(1, r.st.completedSets.size)
        assertEquals(4, r.st.completedSets[0].reps)
        // Rest starts at the last rep, not at confirmation.
        assertEquals(s(7.0), r.st.restStartNanos)
        assertEquals(s(67.0), r.st.restEndNanos)
        assertEquals(2, r.st.setNumber)
    }

    @Test fun passesThroughEndCandidateAndResumesSameSet() {
        val r = Run(m, state())
        r.reps(1.0, 2.0, 3.0)
        // median interval 1 s → candidate after 3 s, timeout 5 s
        r.tickUntil(3.0, 6.5)
        assertEquals(SetPhase.END_CANDIDATE, r.st.phase)
        r.reps(7.0)
        assertEquals(SetPhase.ACTIVE, r.st.phase)
        assertEquals(1, r.st.setNumber)
        assertEquals(4, r.st.currentReps)
    }

    @Test fun endTimeoutAdaptsToRhythm() {
        val fast = state().copy(phase = SetPhase.ACTIVE, currentRepTimes = listOf(s(0.0), s(1.0), s(2.0)))
        assertEquals(5_000 * NANOS_PER_MS, m.endTimeoutNanos(fast))
        val slow = state().copy(phase = SetPhase.ACTIVE, currentRepTimes = listOf(s(0.0), s(4.0), s(8.0)))
        assertEquals(10_000 * NANOS_PER_MS, m.endTimeoutNanos(slow))
        val verySlow = state().copy(phase = SetPhase.ACTIVE, currentRepTimes = listOf(s(0.0), s(7.0)))
        assertEquals(12_000 * NANOS_PER_MS, m.endTimeoutNanos(verySlow))
        assertEquals(6_000 * NANOS_PER_MS, m.endTimeoutNanos(state()))
        assertTrue(m.endCandidateAfterNanos(slow) < m.endTimeoutNanos(slow))
    }

    @Test fun restCompletesAndNeverStartsASetByItself() {
        val r = Run(m, state(restMs = 30_000))
        r.reps(1.0, 2.0, 3.0).tickUntil(3.0, 40.0)
        assertEquals(SetPhase.REST_COMPLETE, r.st.phase)
        assertTrue(r.effects.contains(SessionEffect.RestComplete))
        r.tickUntil(40.0, 120.0, 1.0)
        assertEquals(SetPhase.REST_COMPLETE, r.st.phase)
        assertEquals(1, r.st.completedSets.size)
    }

    @Test fun earlyNextSetInterruptsRest() {
        val r = Run(m, state(restMs = 90_000))
        r.reps(1.0, 2.0, 3.0).tickUntil(3.0, 20.0)
        assertEquals(SetPhase.REST, r.st.phase)
        r.reps(30.0, 31.0, 32.0)
        assertEquals(SetPhase.ACTIVE, r.st.phase)
        assertEquals(2, r.st.setNumber)
        assertEquals(null, r.st.restEndNanos)
        r.tickUntil(32.0, 45.0)
        assertEquals(listOf(3, 3), r.st.completedSets.map { it.reps })
    }

    @Test fun singleTapSetIsDiscardedAndRestRestored() {
        val r = Run(m, state(CountMode.TAP, restMs = 60_000))
        r.reps(1.0, 2.0, 3.0).tickUntil(3.0, 15.0)
        val restEnd = r.st.restEndNanos
        r.reps(20.0) // accidental tap during rest
        assertEquals(SetPhase.ACTIVE, r.st.phase)
        r.tickUntil(20.0, 30.0)
        assertEquals(SetPhase.REST, r.st.phase)
        assertEquals(restEnd, r.st.restEndNanos)
        assertEquals(1, r.st.completedSets.size)
        assertEquals(2, r.st.setNumber)
        assertTrue(r.effects.any { it is SessionEffect.SetDiscarded })
    }

    @Test fun singleTapFromReadyGoesBackToReady() {
        val r = Run(m, state(CountMode.TAP))
        r.reps(1.0).tickUntil(1.0, 10.0)
        assertEquals(SetPhase.READY, r.st.phase)
        assertEquals(0, r.st.completedSets.size)
    }

    @Test fun manualEndSetStartsRestNow() {
        val r = Run(m, state())
        r.reps(1.0, 2.0).on(SessionInput.EndSet, 4.0)
        assertEquals(SetPhase.REST, r.st.phase)
        assertEquals(s(4.0), r.st.restStartNanos)
    }

    @Test fun pauseFreezesRestAndResumeShiftsIt() {
        val r = Run(m, state(restMs = 60_000))
        r.reps(1.0, 2.0, 3.0).tickUntil(3.0, 10.0)
        val end = r.st.restEndNanos!!
        r.on(SessionInput.Pause, 20.0)
        assertEquals(SetPhase.PAUSED, r.st.phase)
        assertEquals(43_000L, RestTimer.remainingMs(r.st, s(50.0)))
        r.reps(25.0) // ignored while paused
        assertEquals(1, r.st.completedSets.size)
        r.tickUntil(20.0, 200.0, 1.0)
        assertEquals(SetPhase.PAUSED, r.st.phase)
        r.on(SessionInput.Resume, 200.0)
        assertEquals(SetPhase.REST, r.st.phase)
        assertEquals(end + s(180.0), r.st.restEndNanos)
    }

    @Test fun adjustCorrectsCurrentOrLastSet() {
        val r = Run(m, state())
        r.on(SessionInput.Adjust(+1), 1.0) // READY: +1 is a manual rep
        assertEquals(SetPhase.ACTIVE, r.st.phase)
        r.on(SessionInput.ManualRep, 2.0).on(SessionInput.Adjust(+1), 2.5)
        assertEquals(3, r.st.currentReps)
        r.on(SessionInput.Adjust(-1), 2.6)
        assertEquals(2, r.st.currentReps)
        r.on(SessionInput.EndSet, 3.0)
        r.on(SessionInput.Adjust(+1), 4.0)
        assertEquals(3, r.st.completedSets.last().reps)
        r.on(SessionInput.Adjust(-5), 4.0)
        assertEquals(1, r.st.completedSets.last().reps)
    }

    @Test fun switchModeKeepsSetsAndRecordsModePerSet() {
        val r = Run(m, state())
        r.reps(1.0, 2.0, 3.0).tickUntil(3.0, 10.0)
        r.on(SessionInput.SwitchMode(CountMode.TAP), 11.0)
        r.reps(20.0, 21.0).tickUntil(21.0, 30.0)
        assertEquals(listOf(CountMode.MOTION, CountMode.TAP), r.st.completedSets.map { it.mode })
    }

    @Test fun endWorkoutClosesRunningSetAndSummarises() {
        val r = Run(m, state())
        r.reps(1.0, 2.0, 3.0).tickUntil(3.0, 10.0)
        r.reps(70.0, 71.0)
        r.on(SessionInput.EndWorkout, 75.0)
        assertTrue(r.st.isEnded)
        val sum = WorkoutSummary.from(r.st, s(75.0))
        assertEquals(2, sum.totalSets)
        assertEquals(5, sum.totalReps)
        assertEquals(listOf(3, 2), sum.repsPerSet)
        assertEquals(75_000L, sum.durationMs)
        // Nothing changes after the end.
        r.reps(80.0)
        assertEquals(5, r.st.totalReps)
    }

    @Test fun restTimerFormatting() {
        assertEquals("1:00", RestTimer.format(60_000))
        assertEquals("0:01", RestTimer.format(1))
        assertEquals("2:05", RestTimer.format(124_100))
        assertEquals("1:02:03", WorkoutSummary.formatDuration(3_723_000))
    }
}
