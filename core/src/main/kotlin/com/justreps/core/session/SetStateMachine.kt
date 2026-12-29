package com.justreps.core.session

import com.justreps.core.model.CountMode
import com.justreps.core.model.NANOS_PER_MS
import com.justreps.core.params.SetParams
import com.justreps.core.signal.SignalMath

/**
 * Pure reducer for sets and rest: (state, input, now) → (state, effects).
 *
 * READY ──rep──▶ ACTIVE ──quiet─▶ END_CANDIDATE ──quiet longer─▶ REST ──time─▶ REST_COMPLETE
 *                  ▲                    │rep                       │rep            │rep
 *                  └────────────────────┘◀─────── next set ─────────┴───────────────┘
 * Any phase ──Pause─▶ PAUSED ──Resume─▶ previous phase.
 *
 * Rest is anchored to the last rep, not to the moment the end was confirmed.
 *
 * With a target ([SessionState.targetReps]): the rep that reaches it emits [SessionEffect.TargetReached]
 * and moves the set straight to END_CANDIDATE; it then ends after the short [targetGraceNanos] without
 * reps. Reps during the grace keep counting in the same set (and restart the grace).
 */
class SetStateMachine(private val params: SetParams = SetParams()) {

    fun reduce(s: SessionState, input: SessionInput, now: Long): Transition {
        if (s.isEnded) return Transition(s, emptyList())
        val effects = ArrayList<SessionEffect>()
        val next = when (input) {
            is SessionInput.Reps -> if (s.phase == SetPhase.PAUSED) s else addReps(s, input.timesNanos, now, effects)
            SessionInput.ManualRep -> if (s.phase == SetPhase.PAUSED) s else addReps(s, listOf(now), now, effects)
            is SessionInput.Adjust -> adjust(s, input.delta, now, effects)
            SessionInput.EndSet -> if (s.phase == SetPhase.ACTIVE || s.phase == SetPhase.END_CANDIDATE) finishSet(s, now, now, effects) else s
            SessionInput.Pause -> if (s.phase == SetPhase.PAUSED) s else s.copy(phase = SetPhase.PAUSED, pausedFrom = s.phase, pausedAtNanos = now)
            SessionInput.Resume -> resume(s, now)
            is SessionInput.SwitchMode -> s.copy(mode = input.mode)
            SessionInput.Tick -> tick(s, now, effects)
            SessionInput.EndWorkout -> endWorkout(s, now, effects)
        }
        if (next.phase != s.phase) effects.add(0, SessionEffect.PhaseChanged(s.phase, next.phase))
        return Transition(next, effects)
    }

    /** Silence after which an ACTIVE set becomes END_CANDIDATE. */
    fun endCandidateAfterNanos(s: SessionState): Long {
        val timeout = endTimeoutNanos(s)
        val median = medianIntervalNanos(s) ?: return minOf(params.endCandidateMinMs * NANOS_PER_MS, timeout - 1000 * NANOS_PER_MS)
        val v = maxOf(params.endCandidateMinMs * NANOS_PER_MS, (params.endCandidateFactor * median).toLong())
        return minOf(v, timeout - 1000 * NANOS_PER_MS)
    }

    /** Silence after which the set is considered finished. Adapts to the rhythm of the set. */
    fun endTimeoutNanos(s: SessionState): Long {
        val median = medianIntervalNanos(s) ?: return params.endTimeoutDefaultMs * NANOS_PER_MS
        return (params.endTimeoutFactor * median).toLong()
            .coerceIn(params.endTimeoutMinMs * NANOS_PER_MS, params.endTimeoutMaxMs * NANOS_PER_MS)
    }

    /**
     * Silence after which a set that reached its target ends, counted from its last rep (or from the
     * moment the target was reached, if later). Short, but long enough for one more rep at the set's tempo.
     */
    fun targetGraceNanos(s: SessionState): Long {
        val min = params.targetGraceMs * NANOS_PER_MS
        val byTempo = medianIntervalNanos(s)?.let { (params.targetGraceFactor * it).toLong() } ?: 0L
        return minOf(maxOf(min, byTempo), endTimeoutNanos(s))
    }

    private fun medianIntervalNanos(s: SessionState): Long? {
        if (s.currentRepTimes.size < 2) return null
        val sorted = s.currentRepTimes.sorted()
        return SignalMath.medianLong(sorted.zipWithNext { a, b -> b - a })
    }

    private fun addReps(s: SessionState, times: List<Long>, now: Long, effects: MutableList<SessionEffect>): SessionState {
        if (times.isEmpty()) return s
        val sorted = times.sorted()
        return when (s.phase) {
            SetPhase.READY, SetPhase.REST, SetPhase.REST_COMPLETE -> {
                val saved = if (s.phase != SetPhase.READY && s.restStartNanos != null && s.restEndNanos != null) {
                    SavedRest(s.phase, s.restStartNanos, s.restEndNanos)
                } else null
                val ns = s.copy(
                    phase = SetPhase.ACTIVE,
                    currentRepTimes = sorted,
                    currentAdjust = 0,
                    lastActivityNanos = sorted.last(),
                    restStartNanos = null,
                    restEndNanos = null,
                    savedRest = saved,
                    targetReachedNanos = null,
                )
                effects += SessionEffect.SetStarted(s.setNumber)
                effects += SessionEffect.RepsCounted(sorted.size, ns.currentReps)
                checkTarget(ns, now, effects)
            }
            SetPhase.ACTIVE, SetPhase.END_CANDIDATE -> {
                val ns = s.copy(
                    // Past the target the set stays a candidate: the grace restarts from this rep.
                    phase = if (s.targetReachedNanos != null) SetPhase.END_CANDIDATE else SetPhase.ACTIVE,
                    currentRepTimes = s.currentRepTimes + sorted,
                    lastActivityNanos = maxOf(s.lastActivityNanos ?: sorted.last(), sorted.last()),
                )
                effects += SessionEffect.RepsCounted(sorted.size, ns.currentReps)
                checkTarget(ns, now, effects)
            }
            SetPhase.PAUSED -> s
        }
    }

    /**
     * First time the running set is at or above the target: haptic cue and straight to END_CANDIDATE,
     * so the set ends after the short grace instead of the normal inactivity wait.
     */
    private fun checkTarget(s: SessionState, now: Long, effects: MutableList<SessionEffect>): SessionState {
        val target = s.activeTarget ?: return s
        if (s.targetReachedNanos != null || s.currentReps < target) return s
        effects += SessionEffect.TargetReached(s.setNumber, s.currentReps)
        val at = if (s.phase == SetPhase.PAUSED) s.pausedAtNanos ?: now else now
        return withSetPhase(s, SetPhase.END_CANDIDATE).copy(targetReachedNanos = at)
    }

    /** Changes the phase of the running set; while paused, the phase it resumes to. */
    private fun withSetPhase(s: SessionState, phase: SetPhase): SessionState =
        if (s.phase == SetPhase.PAUSED) s.copy(pausedFrom = phase) else s.copy(phase = phase)

    private fun adjust(s: SessionState, delta: Int, now: Long, effects: MutableList<SessionEffect>): SessionState {
        return when (s.effectivePhase) {
            SetPhase.ACTIVE, SetPhase.END_CANDIDATE -> {
                val newAdjust = s.currentAdjust + delta
                val ns = s.copy(currentAdjust = newAdjust.coerceAtLeast(-s.currentRepTimes.size))
                if (ns.currentReps != s.currentReps) effects += SessionEffect.RepsCounted(ns.currentReps - s.currentReps, ns.currentReps)
                val target = ns.activeTarget
                when {
                    // A correction that brings the set up to the target counts as reaching it.
                    delta > 0 -> checkTarget(ns, now, effects)
                    // A correction that takes it back below the target: the set is not done after all.
                    target != null && ns.targetReachedNanos != null && ns.currentReps < target ->
                        withSetPhase(ns, SetPhase.ACTIVE).copy(targetReachedNanos = null)
                    else -> ns
                }
            }
            SetPhase.REST, SetPhase.REST_COMPLETE -> {
                val last = s.completedSets.lastOrNull() ?: return s
                val fixed = last.copy(reps = (last.reps + delta).coerceAtLeast(1))
                s.copy(completedSets = s.completedSets.dropLast(1) + fixed)
            }
            SetPhase.READY -> if (delta > 0 && s.phase != SetPhase.PAUSED) addReps(s, listOf(now), now, effects) else s
            SetPhase.PAUSED -> s
        }
    }

    private fun tick(s: SessionState, now: Long, effects: MutableList<SessionEffect>): SessionState {
        return when (s.phase) {
            SetPhase.ACTIVE, SetPhase.END_CANDIDATE -> {
                val last = s.lastActivityNanos ?: return s
                val reached = s.targetReachedNanos
                if (reached != null) {
                    return if (now - maxOf(last, reached) >= targetGraceNanos(s)) finishSet(s, last, now, effects)
                    else if (s.phase == SetPhase.ACTIVE) s.copy(phase = SetPhase.END_CANDIDATE) else s
                }
                val quiet = now - last
                when {
                    quiet >= endTimeoutNanos(s) -> finishSet(s, last, now, effects)
                    quiet >= endCandidateAfterNanos(s) && s.phase == SetPhase.ACTIVE -> s.copy(phase = SetPhase.END_CANDIDATE)
                    else -> s
                }
            }
            SetPhase.REST -> {
                val end = s.restEndNanos ?: return s
                if (now >= end) {
                    effects += SessionEffect.RestComplete
                    s.copy(phase = SetPhase.REST_COMPLETE)
                } else s
            }
            else -> s
        }
    }

    /** Closes the running set; rest starts at [restAnchor] (last rep for automatic ends, now for manual). */
    private fun finishSet(s: SessionState, restAnchor: Long, now: Long, effects: MutableList<SessionEffect>): SessionState {
        val reps = s.currentReps
        val discard = reps == 0 || (s.mode == CountMode.TAP && reps == 1 && params.discardSingleTapSet)
        if (discard) {
            effects += SessionEffect.SetDiscarded(s.setNumber)
            val saved = s.savedRest
            val cleared = s.copy(currentRepTimes = emptyList(), currentAdjust = 0, lastActivityNanos = null, savedRest = null, targetReachedNanos = null)
            return if (saved == null) {
                cleared.copy(phase = SetPhase.READY, restStartNanos = null, restEndNanos = null)
            } else {
                val done = now >= saved.restEndNanos
                if (done && saved.phase == SetPhase.REST) effects += SessionEffect.RestComplete
                cleared.copy(
                    phase = if (done) SetPhase.REST_COMPLETE else SetPhase.REST,
                    restStartNanos = saved.restStartNanos,
                    restEndNanos = saved.restEndNanos,
                )
            }
        }
        val start = s.currentRepTimes.minOrNull() ?: restAnchor
        val record = SetRecord(s.setNumber, reps, s.mode, start, s.lastActivityNanos ?: restAnchor)
        val restEnd = restAnchor + s.restDurationMs * NANOS_PER_MS
        val restDone = now >= restEnd
        effects += SessionEffect.SetEnded(record)
        if (restDone) effects += SessionEffect.RestComplete
        return s.copy(
            phase = if (restDone) SetPhase.REST_COMPLETE else SetPhase.REST,
            setNumber = s.setNumber + 1,
            currentRepTimes = emptyList(),
            currentAdjust = 0,
            lastActivityNanos = null,
            completedSets = s.completedSets + record,
            restStartNanos = restAnchor,
            restEndNanos = restEnd,
            savedRest = null,
            targetReachedNanos = null,
        )
    }

    private fun resume(s: SessionState, now: Long): SessionState {
        if (s.phase != SetPhase.PAUSED) return s
        val delta = now - (s.pausedAtNanos ?: now)
        return s.copy(
            phase = s.pausedFrom ?: SetPhase.READY,
            pausedFrom = null,
            pausedAtNanos = null,
            restStartNanos = s.restStartNanos?.plus(delta),
            restEndNanos = s.restEndNanos?.plus(delta),
            lastActivityNanos = s.lastActivityNanos?.plus(delta),
            targetReachedNanos = s.targetReachedNanos?.plus(delta),
            savedRest = s.savedRest?.let { it.copy(restStartNanos = it.restStartNanos + delta, restEndNanos = it.restEndNanos + delta) },
        )
    }

    private fun endWorkout(s: SessionState, now: Long, effects: MutableList<SessionEffect>): SessionState {
        var st = if (s.phase == SetPhase.PAUSED) resume(s, now) else s
        if (st.phase == SetPhase.ACTIVE || st.phase == SetPhase.END_CANDIDATE) {
            st = finishSet(st, st.lastActivityNanos ?: now, now, ArrayList())
        }
        effects += SessionEffect.WorkoutEnded
        return st.copy(endedAtNanos = now)
    }
}
