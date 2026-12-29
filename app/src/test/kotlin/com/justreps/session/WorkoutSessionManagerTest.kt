package com.justreps.session

import com.justreps.core.model.CountMode
import com.justreps.core.model.ImuSample
import com.justreps.core.model.SensorType
import com.justreps.core.model.TapSensitivity
import com.justreps.core.session.SessionInput
import com.justreps.core.session.SessionState
import com.justreps.core.session.SetPhase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * End-to-end session flow on the JVM: fake sensors emit taps in virtual time, the real engine counts
 * them, sets end, rest runs out, haptics fire and snapshots are written.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutSessionManagerTest {

    private class FakeHaptics : Haptics {
        var reps = 0; var setEnds = 0; var restCompletes = 0; var targets = 0
        override fun rep(): Long { reps++; return 30 }
        override fun targetReached(): Long { targets++; return 330 }
        override fun setEnded(): Long { setEnds++; return 230 }
        override fun restComplete(): Long { restCompletes++; return 1500 }
    }

    private class MemoryStore : SnapshotStore {
        var snapshot: SessionSnapshot? = null
        var saves = 0
        override fun save(snapshot: SessionSnapshot) { this.snapshot = snapshot; saves++ }
        override fun load(): SessionSnapshot? = snapshot
        override fun clear() { snapshot = null }
    }

    /** Emits an accelerometer stream at 100 Hz in virtual time with taps at the given seconds. */
    private class TapSource(private val scope: TestScope, private val tapTimesS: List<Double>, private val untilS: Double) : SampleSource {
        var collectors = 0
        override val hasAccelerometer = true
        override val hasGyroscope = false
        override fun samples(config: SensorConfig): Flow<ImuSample> = flow {
            while (true) {
                val tMs = scope.testScheduler.currentTime
                val t = tMs / 1000.0
                if (t > untilS) { delay(1000); continue }
                val z = 9.81 + tapTimesS.sumOf { impulse(t - it) }
                emit(ImuSample(tMs * 1_000_000L, SensorType.ACCEL, 0.1f, 0.2f, z.toFloat()))
                delay(10)
            }
        }.onStart { collectors++ }.onCompletion { collectors-- }

        private fun impulse(dt: Double): Double {
            if (dt < 0) return 0.0
            return if (dt < 0.02) 12.0 * sin(PI * dt / 0.02)
            else -4.0 * exp(-(dt - 0.02) / 0.012) * sin(2 * PI * 60 * (dt - 0.02))
        }
    }

    private fun TestScope.manager(source: SampleSource, haptics: Haptics, store: SnapshotStore): WorkoutSessionManager {
        val d = StandardTestDispatcher(testScheduler)
        return WorkoutSessionManager(
            clock = { testScheduler.currentTime * 1_000_000L },
            source = source,
            haptics = haptics,
            store = store,
            engineDispatcher = d,
            ioDispatcher = d,
        )
    }

    private val tapConfig = StartConfig(CountMode.TAP, restMs = 30_000, tapSensitivity = TapSensitivity.MEDIUM, tapCalibration = null, repHaptics = true)

    @Test fun tapWorkoutRunsThroughSetsRestAndSummary() = runTest {
        val set1 = (0 until 5).map { 2.0 + it * 1.5 }   // last tap at 8.0 s
        val set2 = (0 until 4).map { 50.0 + it * 1.5 }
        val source = TapSource(this, set1 + set2, untilS = 80.0)
        val haptics = FakeHaptics()
        val store = MemoryStore()
        val m = manager(source, haptics, store)

        try {
        m.start(tapConfig)
        runCurrent()
        assertEquals(SetPhase.READY, m.state.value!!.phase)
        assertEquals(1, source.collectors)

        advanceTimeBy(9_000)
        assertEquals(SetPhase.ACTIVE, m.state.value!!.phase)
        assertEquals(5, m.state.value!!.currentReps)
        assertEquals(5, haptics.reps)

        advanceTimeBy(8_000) // quiet → set ends ~5 s after the last tap
        val resting = m.state.value!!
        assertEquals(SetPhase.REST, resting.phase)
        assertEquals(listOf(5), resting.completedSets.map { it.reps })
        assertEquals(1, haptics.setEnds)
        // Rest anchored to the last tap (≈ 8.0 s), not to when the end was confirmed.
        assertEquals(8.0 + 30.0, resting.restEndNanos!! / 1e9, 0.1)
        assertNotNull(store.snapshot)

        advanceTimeBy(22_000) // t ≈ 39 s
        assertEquals(SetPhase.REST_COMPLETE, m.state.value!!.phase)
        assertEquals(1, haptics.restCompletes)

        advanceTimeBy(16_000) // t ≈ 55 s, second set at 50–54.5 s
        assertEquals(SetPhase.ACTIVE, m.state.value!!.phase)
        assertEquals(2, m.state.value!!.setNumber)

        m.command(SessionInput.EndWorkout)
        runCurrent()
        val ended = m.state.value!!
        assertTrue(ended.isEnded)
        assertEquals(listOf(5, 4), ended.completedSets.map { it.reps })
        assertEquals(0, source.collectors) // sensors released at the end
        assertNull(store.snapshot)

        m.dismissSummary()
        runCurrent()
        assertNull(m.state.value)
        } finally { m.close() }
    }

    @Test fun pauseReleasesSensorsAndResumeRestartsThem() = runTest {
        val source = TapSource(this, emptyList(), untilS = 100.0)
        val m = manager(source, FakeHaptics(), MemoryStore())
        m.start(tapConfig)
        runCurrent()
        assertEquals(1, source.collectors)
        m.command(SessionInput.Pause)
        runCurrent()
        assertEquals(SetPhase.PAUSED, m.state.value!!.phase)
        assertEquals(0, source.collectors)
        m.command(SessionInput.Resume)
        runCurrent()
        assertEquals(1, source.collectors)
        m.command(SessionInput.EndWorkout)
        runCurrent()
    }

    @Test fun manualRepsAndModeSwitchKeepTheSession() = runTest {
        val source = TapSource(this, emptyList(), untilS = 100.0)
        val m = manager(source, FakeHaptics(), MemoryStore())
        m.start(tapConfig)
        runCurrent()
        m.command(SessionInput.Adjust(+1))
        m.command(SessionInput.ManualRep)
        runCurrent()
        assertEquals(2, m.state.value!!.currentReps)
        m.command(SessionInput.SwitchMode(CountMode.MOTION))
        runCurrent()
        assertEquals(CountMode.MOTION, m.state.value!!.mode)
        assertEquals(2, m.state.value!!.currentReps)
        assertEquals(1, source.collectors)
        m.command(SessionInput.EndSet)
        runCurrent()
        assertEquals(SetPhase.REST, m.state.value!!.phase)
        m.command(SessionInput.EndWorkout)
        runCurrent()
    }

    @Test fun restoresASavedSessionOnTheSameBoot() = runTest {
        advanceTimeBy(100_000)
        val store = MemoryStore()
        val saved = SessionState(CountMode.TAP, 60_000, sessionStartNanos = 10_000_000_000L)
            .copy(phase = SetPhase.REST, setNumber = 3, restStartNanos = 90_000_000_000L, restEndNanos = 150_000_000_000L)
        store.snapshot = SessionSnapshot(saved, TapSensitivity.HIGH, null, true, savedAtNanos = 95_000_000_000L)
        val m = manager(TapSource(this, emptyList(), 0.0), FakeHaptics(), store)
        assertTrue(m.restore())
        runCurrent()
        assertEquals(SetPhase.REST, m.state.value!!.phase)
        assertEquals(3, m.state.value!!.setNumber)
        m.command(SessionInput.EndWorkout)
        runCurrent()
    }

    @Test fun targetCuesOnceAndEndsTheSetEarly() = runTest {
        val taps = (0 until 6).map { 2.0 + it * 1.5 } // 2.0 … 9.5 s
        val source = TapSource(this, taps, untilS = 60.0)
        val haptics = FakeHaptics()
        val m = manager(source, haptics, MemoryStore())
        try {
            m.start(tapConfig.copy(targetReps = 5))
            runCurrent()
            assertEquals(5, m.state.value!!.targetReps)
            advanceTimeBy(8_300) // 5th tap at 8.0 s
            assertEquals(5, m.state.value!!.currentReps)
            assertEquals(SetPhase.END_CANDIDATE, m.state.value!!.phase)
            assertEquals(1, haptics.targets)
            assertEquals(4, haptics.reps) // the 5th rep got the target pattern instead of the tick
            advanceTimeBy(1_500) // 6th tap at 9.5 s, inside the grace: same set, no new cue
            assertEquals(6, m.state.value!!.currentReps)
            assertEquals(1, m.state.value!!.setNumber)
            assertEquals(1, haptics.targets)
            assertEquals(5, haptics.reps)
            advanceTimeBy(2_700) // grace = max(2 s, 1.5 × 1.5 s) = 2.25 s after the last tap
            val resting = m.state.value!!
            assertEquals(SetPhase.REST, resting.phase)
            assertEquals(listOf(6), resting.completedSets.map { it.reps })
            assertEquals(1, haptics.setEnds)
            assertEquals(9.5 + 30.0, resting.restEndNanos!! / 1e9, 0.1)
            m.command(SessionInput.EndWorkout)
            runCurrent()
        } finally { m.close() }
    }

    @Test fun snapshotsSavedBeforeTargetsExistedStillRestore() = runTest {
        advanceTimeBy(100_000)
        // A snapshot written by the previous version: no targetReps / targetReachedNanos fields.
        val oldJson = """{"state":{"mode":"TAP","restDurationMs":60000,"sessionStartNanos":10000000000,""" +
            """"phase":"REST","setNumber":3,"restStartNanos":90000000000,"restEndNanos":150000000000},""" +
            """"tapSensitivity":"HIGH","repHaptics":true,"savedAtNanos":95000000000}"""
        val decoded = Json { ignoreUnknownKeys = true }.decodeFromString(SessionSnapshot.serializer(), oldJson)
        assertNull(decoded.state.targetReps)
        val store = MemoryStore().apply { snapshot = decoded }
        val m = manager(TapSource(this, emptyList(), 0.0), FakeHaptics(), store)
        assertTrue(m.restore())
        runCurrent()
        assertEquals(SetPhase.REST, m.state.value!!.phase)
        assertEquals(3, m.state.value!!.setNumber)
        assertNull(m.state.value!!.targetReps)
        m.command(SessionInput.EndWorkout)
        runCurrent()
    }

    @Test fun rejectsSnapshotsFromAPreviousBoot() = runTest {
        advanceTimeBy(5_000)
        val store = MemoryStore()
        val saved = SessionState(CountMode.TAP, 60_000, sessionStartNanos = 0)
        // Saved "later" than now on the monotonic clock → the watch rebooted since.
        store.snapshot = SessionSnapshot(saved, TapSensitivity.MEDIUM, null, true, savedAtNanos = 900_000_000_000L)
        val m = manager(TapSource(this, emptyList(), 0.0), FakeHaptics(), store)
        assertFalse(m.restore())
        assertNull(store.snapshot)
        assertNull(m.state.value)
    }
}
