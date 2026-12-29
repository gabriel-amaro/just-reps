package com.justreps.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.justreps.JustRepsApplication
import com.justreps.core.model.CountMode
import com.justreps.core.model.TapSensitivity
import com.justreps.core.session.SessionInput
import com.justreps.core.session.SessionState
import com.justreps.core.tap.TapCalibration
import com.justreps.data.Settings
import com.justreps.service.WorkoutService
import com.justreps.session.StartConfig
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Thin bridge between the screens and the app singletons. */
class WorkoutViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app as JustRepsApplication
    private val manager = graph.sessionManager

    val settings: StateFlow<Settings?> = graph.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val session: StateFlow<SessionState?> = manager.state
    val repPulses: SharedFlow<Int> = manager.repPulses
    val hasAccelerometer: Boolean = graph.sensors.hasAccelerometer

    init {
        // Coming back after the process was killed mid-workout: resume it.
        viewModelScope.launch {
            if (manager.state.value == null && manager.restore()) WorkoutService.start(app)
        }
    }

    fun start() {
        val s = settings.value ?: Settings()
        manager.start(StartConfig(s.mode, s.restSeconds * 1000L, s.tapSensitivity, s.tapCalibration, s.repHaptics, s.targetOrNull))
        WorkoutService.start(getApplication())
    }

    fun command(input: SessionInput) = manager.command(input)

    fun switchMode() {
        val current = session.value?.mode ?: return
        val next = if (current == CountMode.MOTION) CountMode.TAP else CountMode.MOTION
        manager.command(SessionInput.SwitchMode(next))
        viewModelScope.launch { graph.settings.setMode(next) }
    }

    fun dismissSummary() = manager.dismissSummary()

    fun setRest(seconds: Int) = viewModelScope.launch { graph.settings.setRestSeconds(seconds) }

    fun setTargetReps(reps: Int) = viewModelScope.launch { graph.settings.setTargetReps(reps) }

    fun toggleMode() = viewModelScope.launch {
        val m = settings.value?.mode ?: CountMode.MOTION
        graph.settings.setMode(if (m == CountMode.MOTION) CountMode.TAP else CountMode.MOTION)
    }

    fun setSensitivity(s: TapSensitivity) = viewModelScope.launch {
        graph.settings.setTapSensitivity(s)
        manager.updateTapConfig(s, settings.value?.tapCalibration)
    }

    fun setRepHaptics(enabled: Boolean) = viewModelScope.launch {
        graph.settings.setRepHaptics(enabled)
        manager.setRepHaptics(enabled)
    }

    fun saveCalibration(c: TapCalibration?) = viewModelScope.launch {
        graph.settings.setTapCalibration(c)
        manager.updateTapConfig(settings.value?.tapSensitivity ?: TapSensitivity.MEDIUM, c)
    }

    fun markNotificationAsked() = viewModelScope.launch { graph.settings.setNotificationPermissionAsked() }
}
