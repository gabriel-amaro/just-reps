package com.justreps.core.engine

import com.justreps.core.detect.DetectorPhase
import com.justreps.core.detect.RepDetector
import com.justreps.core.detect.RepEvent
import com.justreps.core.model.CountMode
import com.justreps.core.model.ImuSample
import com.justreps.core.model.TapSensitivity
import com.justreps.core.motion.MotionRepDetector
import com.justreps.core.params.DetectorParams
import com.justreps.core.session.SessionEffect
import com.justreps.core.session.SessionInput
import com.justreps.core.session.SessionState
import com.justreps.core.session.SetPhase
import com.justreps.core.session.SetStateMachine
import com.justreps.core.tap.TapCalibration
import com.justreps.core.tap.TapRepDetector

/** Something worth logging in diagnostics: a recognised rep event or a phase change. */
data class EngineLogEntry(val tNanos: Long, val kind: String, val detail: String)

/**
 * Glue between a rep detector and the set state machine. Android-free, so the exact same logic runs
 * on the watch, in unit tests and in the desktop replay tool.
 *
 * Not thread-safe: call from one thread (the app uses a single-threaded dispatcher).
 */
class WorkoutEngine(
    val params: DetectorParams,
    initialState: SessionState,
    tapSensitivity: TapSensitivity = TapSensitivity.MEDIUM,
    tapCalibration: TapCalibration? = null,
) {
    private val machine = SetStateMachine(params.set)
    val motion = MotionRepDetector(params.motion)
    val tap = TapRepDetector(params.tap, tapSensitivity, tapCalibration)

    var state: SessionState = initialState
        private set

    /** Listener for diagnostics; null in normal use. */
    var log: ((EngineLogEntry) -> Unit)? = null

    /** Called with the rep timestamps of every detector event (diagnostics, replay). */
    var onDetectorReps: ((RepEvent) -> Unit)? = null

    private val detector: RepDetector get() = if (state.mode == CountMode.MOTION) motion else tap

    init { syncDetectorPhase(null) }

    /** Feeds one sensor sample. Ignored while paused or after the workout ended. */
    fun onSample(sample: ImuSample): List<SessionEffect> {
        if (state.phase == SetPhase.PAUSED || state.isEnded) return emptyList()
        val events = detector.onSample(sample)
        if (events.isEmpty()) return emptyList()
        val out = ArrayList<SessionEffect>()
        for (e in events) {
            log?.invoke(EngineLogEntry(e.detectedAtNanos, if (state.mode == CountMode.TAP) "TAP" else "REP", repDetail(e)))
            onDetectorReps?.invoke(e)
            out += apply(SessionInput.Reps(e.repTimesNanos), e.detectedAtNanos)
        }
        return out
    }

    private fun repDetail(e: RepEvent): String =
        if (e.repTimesNanos.size == 1) "rep@${e.repTimesNanos[0]}" else "${e.repTimesNanos.size} reps (retroactive)"

    /** Advances time-based transitions (end of set, end of rest). Call regularly. */
    fun tick(now: Long): List<SessionEffect> = apply(SessionInput.Tick, now)

    /** User commands: manual rep, ±1, end set, pause/resume, end workout. */
    fun command(input: SessionInput, now: Long): List<SessionEffect> {
        if (input is SessionInput.SwitchMode && input.mode != state.mode) {
            detector.reset()
            val effects = apply(input, now)
            detector.reset()
            syncDetectorPhase(null)
            return effects
        }
        if (input == SessionInput.Resume) detector.reset()
        return apply(input, now)
    }

    fun setTapConfig(sensitivity: TapSensitivity, calibration: TapCalibration?) = tap.configure(sensitivity, calibration)

    /** Masks detection until [tNanos] (the watch's own vibration shakes the accelerometer). */
    fun suppressDetection(tNanos: Long) = detector.suppressUntil(tNanos)

    fun debugInfo(): Map<String, String> = detector.debugInfo()

    private fun apply(input: SessionInput, now: Long): List<SessionEffect> {
        val before = state.phase
        val t = machine.reduce(state, input, now)
        state = t.state
        if (state.phase != before) {
            log?.invoke(EngineLogEntry(now, "STATE", "$before -> ${state.phase}"))
            syncDetectorPhase(before)
        }
        return t.effects
    }

    private fun syncDetectorPhase(@Suppress("UNUSED_PARAMETER") before: SetPhase?) {
        val phase = when (state.effectivePhase) {
            SetPhase.ACTIVE, SetPhase.END_CANDIDATE -> DetectorPhase.IN_SET
            SetPhase.REST, SetPhase.REST_COMPLETE -> DetectorPhase.IDLE_STRICT
            else -> DetectorPhase.IDLE
        }
        if (state.phase != SetPhase.PAUSED) detector.setPhase(phase)
    }

    fun endCandidateAfterNanos(): Long = machine.endCandidateAfterNanos(state)
    fun endTimeoutNanos(): Long = machine.endTimeoutNanos(state)
    fun targetGraceNanos(): Long = machine.targetGraceNanos(state)
}
