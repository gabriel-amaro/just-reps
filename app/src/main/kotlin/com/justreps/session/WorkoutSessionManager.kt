package com.justreps.session

import com.justreps.core.engine.EngineLogEntry
import com.justreps.core.engine.WorkoutEngine
import com.justreps.core.model.CountMode
import com.justreps.core.model.NANOS_PER_MS
import com.justreps.core.model.TapSensitivity
import com.justreps.core.params.DetectorParams
import com.justreps.core.session.SessionEffect
import com.justreps.core.session.SessionInput
import com.justreps.core.session.SessionState
import com.justreps.core.session.SetPhase
import com.justreps.core.tap.TapCalibration
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the running workout: wires sensor samples → [WorkoutEngine] → haptics, persists snapshots and
 * publishes state for the UI and the foreground service.
 *
 * All engine access happens on [engineDispatcher], which must be single-threaded.
 */
class WorkoutSessionManager(
    private val clock: MonotonicClock,
    private val source: SampleSource,
    private val haptics: Haptics,
    private val store: SnapshotStore,
    private val engineDispatcher: CoroutineDispatcher,
    private val ioDispatcher: CoroutineDispatcher,
    private val paramsProvider: () -> DetectorParams = { DetectorParams() },
    private val recorderFactory: (SessionState) -> SessionRecorder? = { null },
    private val tickMillis: Long = 250,
    /** Snapshots older than this are not resumed. */
    private val maxResumeAgeNanos: Long = 3L * 3600 * 1_000_000_000L,
) {
    private val scope = CoroutineScope(SupervisorJob() + engineDispatcher)

    private var engine: WorkoutEngine? = null
    private var tapSensitivity = TapSensitivity.MEDIUM
    private var tapCalibration: TapCalibration? = null
    private var repHaptics = true
    private var recorder: SessionRecorder? = null
    private var sensorJob: Job? = null
    private var tickJob: Job? = null

    private val _state = MutableStateFlow<SessionState?>(null)
    /** Current workout, null when none. Stays non-null with `isEnded` until the summary is dismissed. */
    val state: StateFlow<SessionState?> = _state.asStateFlow()

    private val _repPulses = MutableSharedFlow<Int>(extraBufferCapacity = 16)
    /** Emits the new rep total each time reps are added (drives the UI pulse). */
    val repPulses: SharedFlow<Int> = _repPulses.asSharedFlow()

    private val _debug = MutableStateFlow<Map<String, String>>(emptyMap())
    val debugInfo: StateFlow<Map<String, String>> = _debug.asStateFlow()

    private val _log = MutableSharedFlow<EngineLogEntry>(extraBufferCapacity = 64)
    val log: SharedFlow<EngineLogEntry> = _log.asSharedFlow()

    val hasRunningSession: Boolean get() = _state.value?.let { !it.isEnded } == true

    fun start(config: StartConfig) {
        scope.launch {
            if (engine?.state?.isEnded == false) return@launch
            val now = clock.nowNanos()
            val initial = SessionState(config.mode, config.restMs, sessionStartNanos = now, targetReps = config.targetReps)
            tapSensitivity = config.tapSensitivity
            tapCalibration = config.tapCalibration
            repHaptics = config.repHaptics
            launchEngine(initial)
        }
    }

    /**
     * Resumes a workout saved before the process died (same boot, not too old).
     * Returns true if a session is running afterwards.
     */
    suspend fun restore(): Boolean = withContext(engineDispatcher) {
        if (engine != null) return@withContext !engine!!.state.isEnded
        val snap = withContext(ioDispatcher) { store.load() } ?: return@withContext false
        val now = clock.nowNanos()
        val valid = !snap.state.isEnded && snap.savedAtNanos <= now && now - snap.savedAtNanos < maxResumeAgeNanos
        if (!valid) {
            withContext(ioDispatcher) { store.clear() }
            return@withContext false
        }
        tapSensitivity = snap.tapSensitivity
        tapCalibration = snap.tapCalibration
        repHaptics = snap.repHaptics
        launchEngine(snap.state)
        true
    }

    private fun launchEngine(initial: SessionState) {
        val e = WorkoutEngine(paramsProvider(), initial, tapSensitivity, tapCalibration)
        recorder = recorderFactory(initial)
        e.log = { entry ->
            _log.tryEmit(entry)
            recorder?.onLog(entry)
        }
        engine = e
        publish()
        persist()
        if (initial.phase != SetPhase.PAUSED) startSensors()
        startTicker()
    }

    fun command(input: SessionInput) {
        scope.launch {
            val e = engine ?: return@launch
            if (e.state.isEnded) return@launch
            val before = e.state
            handle(e.command(input, clock.nowNanos()))
            when {
                input == SessionInput.Pause -> stopSensors()
                input == SessionInput.Resume -> startSensors()
                input is SessionInput.SwitchMode && input.mode != before.mode -> { stopSensors(); startSensors() }
                input == SessionInput.EndWorkout -> finish()
            }
            publish()
            persist()
        }
    }

    /** Updates Tap settings for the running session (sensitivity changed in settings). */
    fun updateTapConfig(sensitivity: TapSensitivity, calibration: TapCalibration?) {
        scope.launch {
            tapSensitivity = sensitivity
            tapCalibration = calibration
            engine?.setTapConfig(sensitivity, calibration)
        }
    }

    fun setRepHaptics(enabled: Boolean) {
        scope.launch { repHaptics = enabled }
    }

    /** Leaves the summary screen and forgets the finished workout. */
    fun dismissSummary() {
        scope.launch {
            if (engine?.state?.isEnded == false) return@launch
            engine = null
            _state.value = null
            scope.launch(ioDispatcher) { store.clear() }
        }
    }

    private fun startSensors() {
        if (sensorJob?.isActive == true) return
        val mode = engine?.state?.mode ?: return
        sensorJob = scope.launch {
            source.samples(SensorConfig.forMode(mode)).collect { s ->
                val e = engine ?: return@collect
                recorder?.onSample(s)
                handle(e.onSample(s))
            }
        }
    }

    private fun stopSensors() {
        sensorJob?.cancel()
        sensorJob = null
    }

    private fun startTicker() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (isActive) {
                delay(tickMillis)
                val e = engine ?: break
                if (e.state.isEnded) break
                handle(e.tick(clock.nowNanos()))
                _debug.value = e.debugInfo() + mapOf(
                    "phase" to e.state.phase.name,
                    "endAfter" to "%.1fs".format(e.endTimeoutNanos() / 1e9),
                )
            }
        }
    }

    private fun finish() {
        stopSensors()
        tickJob?.cancel()
        tickJob = null
        recorder?.close(engine?.state)
        recorder = null
    }

    private fun handle(effects: List<SessionEffect>) {
        if (effects.isEmpty()) return
        val e = engine ?: return
        var changed = false
        // The rep that reaches the target gets the target pattern instead of the rep tick.
        val targetHit = effects.any { it is SessionEffect.TargetReached }
        for (effect in effects) {
            when (effect) {
                is SessionEffect.RepsCounted -> if (effect.added > 0) {
                    _repPulses.tryEmit(effect.total)
                    if (repHaptics && !targetHit) vibrated(haptics.rep())
                }
                is SessionEffect.TargetReached -> { vibrated(haptics.targetReached()); changed = true }
                is SessionEffect.SetEnded -> { vibrated(haptics.setEnded()); changed = true }
                SessionEffect.RestComplete -> { vibrated(haptics.restComplete()); changed = true }
                is SessionEffect.PhaseChanged, is SessionEffect.SetStarted, is SessionEffect.SetDiscarded -> changed = true
                SessionEffect.WorkoutEnded -> changed = true
            }
        }
        publish()
        if (changed || effects.any { it is SessionEffect.RepsCounted }) persist()
        if (e.state.isEnded) finish()
    }

    private fun vibrated(durationMs: Long) {
        if (durationMs <= 0) return
        engine?.suppressDetection(clock.nowNanos() + (durationMs + 120) * NANOS_PER_MS)
    }

    private fun publish() {
        _state.value = engine?.state
    }

    private fun persist() {
        val e = engine ?: return
        val snap = SessionSnapshot(e.state, tapSensitivity, tapCalibration, repHaptics, clock.nowNanos())
        scope.launch(ioDispatcher) {
            if (snap.state.isEnded) store.clear() else store.save(snap)
        }
    }

    /** Stops everything (tests; the app keeps one manager for the process lifetime). */
    fun close() {
        scope.coroutineContext[Job]?.cancel()
    }

    /** Current mode helper for UI. */
    fun currentMode(): CountMode? = _state.value?.mode
}
