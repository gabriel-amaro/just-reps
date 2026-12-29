package com.justreps.core.replay

import com.justreps.core.engine.EngineLogEntry
import com.justreps.core.engine.WorkoutEngine
import com.justreps.core.model.CountMode
import com.justreps.core.model.ImuSample
import com.justreps.core.model.NANOS_PER_SECOND
import com.justreps.core.model.TapSensitivity
import com.justreps.core.params.DetectorParams
import com.justreps.core.session.SessionInput
import com.justreps.core.session.SessionState
import com.justreps.core.session.SetRecord
import com.justreps.core.tap.TapCalibration

data class ReplayResult(
    val sets: List<SetRecord>,
    val repTimes: List<Long>,
    val log: List<EngineLogEntry>,
    val finalState: SessionState,
) {
    val totalReps: Int get() = sets.sumOf { it.reps }

    /** Rep-count accuracy against ground truth: 1 − |detected − actual| / actual. */
    fun accuracyAgainst(groundTruth: List<Int>): Double? {
        val actual = groundTruth.sum()
        if (actual <= 0) return null
        return 1.0 - kotlin.math.abs(totalReps - actual).toDouble() / actual
    }
}

/**
 * Runs a list of samples through a fresh [WorkoutEngine] exactly as the watch would, ticking the
 * state machine with sample time. Deterministic: same input and params, same output.
 */
object SessionReplayer {

    fun replay(
        samples: List<ImuSample>,
        mode: CountMode,
        params: DetectorParams = DetectorParams(),
        restMs: Long = 60_000,
        tapSensitivity: TapSensitivity = TapSensitivity.MEDIUM,
        tapCalibration: TapCalibration? = null,
        trailingSilenceSeconds: Long = 15,
        targetReps: Int? = null,
    ): ReplayResult {
        val start = samples.firstOrNull()?.tNanos ?: 0L
        val initial = SessionState(mode, restMs, start, targetReps = targetReps)
        val engine = WorkoutEngine(params, initial, tapSensitivity, tapCalibration)
        val log = ArrayList<EngineLogEntry>()
        engine.log = { log += it }
        val reps = ArrayList<Long>()
        engine.onDetectorReps = { reps += it.repTimesNanos }
        var lastTick = start - NANOS_PER_SECOND
        for (s in samples) {
            engine.onSample(s)
            if (s.tNanos - lastTick >= NANOS_PER_SECOND / 20) {
                engine.tick(s.tNanos); lastTick = s.tNanos
            }
        }
        val end = (samples.lastOrNull()?.tNanos ?: start) + trailingSilenceSeconds * NANOS_PER_SECOND
        engine.tick(end)
        engine.command(SessionInput.EndWorkout, end)
        return ReplayResult(engine.state.completedSets, reps, log, engine.state)
    }

    fun replay(rec: Recording, params: DetectorParams = DetectorParams(), modeOverride: CountMode? = null): ReplayResult {
        val mode = modeOverride ?: rec.meta["mode"]?.let { runCatching { CountMode.valueOf(it) }.getOrNull() } ?: CountMode.MOTION
        val sensitivity = rec.meta["tapSensitivity"]?.let { runCatching { TapSensitivity.valueOf(it) }.getOrNull() } ?: TapSensitivity.MEDIUM
        return replay(rec.samples, mode, params, tapSensitivity = sensitivity)
    }
}
