package com.justreps.core.session

import com.justreps.core.model.CountMode
import kotlinx.serialization.Serializable

/** Phases of a workout session (see docs/ALGORITHMS.md, "Set state machine"). */
@Serializable
enum class SetPhase { READY, ACTIVE, END_CANDIDATE, REST, REST_COMPLETE, PAUSED }

/** A finished set. Times are monotonic nanoseconds. */
@Serializable
data class SetRecord(
    val number: Int,
    val reps: Int,
    val mode: CountMode,
    val startNanos: Long,
    val endNanos: Long,
)

/** Rest that was running when a tentative set started; restored if that set is discarded. */
@Serializable
data class SavedRest(val phase: SetPhase, val restStartNanos: Long, val restEndNanos: Long)

/**
 * Complete, serialisable state of a workout. Everything the UI shows and everything needed to resume
 * after the process dies lives here.
 */
@Serializable
data class SessionState(
    val mode: CountMode,
    val restDurationMs: Long,
    val sessionStartNanos: Long,
    val phase: SetPhase = SetPhase.READY,
    /** Number of the running set, or of the next one when no set is running. */
    val setNumber: Int = 1,
    val currentRepTimes: List<Long> = emptyList(),
    val currentAdjust: Int = 0,
    /** Time of the last rep of the running set (shifted forward by pauses). */
    val lastActivityNanos: Long? = null,
    val completedSets: List<SetRecord> = emptyList(),
    val restStartNanos: Long? = null,
    val restEndNanos: Long? = null,
    val pausedFrom: SetPhase? = null,
    val pausedAtNanos: Long? = null,
    val savedRest: SavedRest? = null,
    val endedAtNanos: Long? = null,
    /** Reps per set the user aims for; null = no target (sets end on inactivity only). */
    val targetReps: Int? = null,
    /**
     * When the running set reached [targetReps] (shifted forward by pauses); null while below it.
     * Set once per set, so the target haptic is not repeated as the set keeps counting.
     */
    val targetReachedNanos: Long? = null,
) {
    val currentReps: Int get() = (currentRepTimes.size + currentAdjust).coerceAtLeast(0)
    val totalReps: Int get() = completedSets.sumOf { it.reps } + if (inSet) currentReps else 0
    val inSet: Boolean get() = phase == SetPhase.ACTIVE || phase == SetPhase.END_CANDIDATE ||
        (phase == SetPhase.PAUSED && (pausedFrom == SetPhase.ACTIVE || pausedFrom == SetPhase.END_CANDIDATE))
    val isEnded: Boolean get() = endedAtNanos != null
    /** The phase that matters for behaviour: while paused, the phase we paused from. */
    val effectivePhase: SetPhase get() = if (phase == SetPhase.PAUSED) pausedFrom ?: SetPhase.READY else phase
    /** The target in effect: null when off (or not a positive number). */
    val activeTarget: Int? get() = targetReps?.takeIf { it > 0 }
}

/** Inputs to the state machine. */
sealed interface SessionInput {
    /** Reps recognised by a detector (several timestamps = retroactive credit). */
    data class Reps(val timesNanos: List<Long>) : SessionInput
    /** A rep entered by hand (Phase 1 flow, or rotary/+1 when no set is running). */
    data object ManualRep : SessionInput
    /** +1 / −1 correction. Applies to the running set, or to the last finished set while resting. */
    data class Adjust(val delta: Int) : SessionInput
    data object EndSet : SessionInput
    data object Pause : SessionInput
    data object Resume : SessionInput
    data class SwitchMode(val mode: CountMode) : SessionInput
    data object Tick : SessionInput
    data object EndWorkout : SessionInput
}

/** Things that happened, so the app can give haptic and visual feedback. */
sealed interface SessionEffect {
    data class RepsCounted(val added: Int, val total: Int) : SessionEffect
    data class SetStarted(val number: Int) : SessionEffect
    data class SetEnded(val record: SetRecord) : SessionEffect
    data class SetDiscarded(val number: Int) : SessionEffect
    data object RestComplete : SessionEffect
    /** The running set just reached the target reps (once per set). The set now ends after a short grace. */
    data class TargetReached(val number: Int, val reps: Int) : SessionEffect
    data class PhaseChanged(val from: SetPhase, val to: SetPhase) : SessionEffect
    data object WorkoutEnded : SessionEffect
}

data class Transition(val state: SessionState, val effects: List<SessionEffect>)
