package com.justreps.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.justreps.core.model.CountMode
import com.justreps.core.model.TapSensitivity
import com.justreps.core.tap.TapCalibration
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** User settings. Rest, target and mode are remembered so the next workout starts with one tap. */
data class Settings(
    val restSeconds: Int = DEFAULT_REST_SECONDS,
    /** Target reps per set, or [TARGET_OFF]. */
    val targetReps: Int = DEFAULT_TARGET_REPS,
    val mode: CountMode = CountMode.MOTION,
    val tapSensitivity: TapSensitivity = TapSensitivity.MEDIUM,
    val repHaptics: Boolean = true,
    val tapCalibration: TapCalibration? = null,
    val notificationPermissionAsked: Boolean = false,
) {
    /** The target to pass to a workout: null when off. */
    val targetOrNull: Int? get() = clampTarget(targetReps).takeIf { it != TARGET_OFF }

    companion object {
        const val DEFAULT_REST_SECONDS = 120

        /** Shorter than this is not a rest (and 0:00 would end the rest the moment it starts). */
        const val REST_MIN_SECONDS = 10

        /** The largest value the minutes:seconds picker can show (59:59). */
        const val REST_MAX_SECONDS = 59 * 60 + 59

        fun clampRest(seconds: Int): Int = seconds.coerceIn(REST_MIN_SECONDS, REST_MAX_SECONDS)

        const val DEFAULT_TARGET_REPS = 10

        /** No target: sets end on inactivity only. */
        const val TARGET_OFF = 0

        const val TARGET_MAX_REPS = 50

        /** 0 or less means off; anything above the maximum becomes the maximum. */
        fun clampTarget(reps: Int): Int = reps.coerceIn(TARGET_OFF, TARGET_MAX_REPS)
    }
}

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val rest = intPreferencesKey("rest_seconds")
        val target = intPreferencesKey("target_reps")
        val mode = stringPreferencesKey("mode")
        val sensitivity = stringPreferencesKey("tap_sensitivity")
        val repHaptics = booleanPreferencesKey("rep_haptics")
        val calPeak = doublePreferencesKey("tap_cal_peak")
        val calJerk = doublePreferencesKey("tap_cal_jerk")
        val notifAsked = booleanPreferencesKey("notif_asked")
    }

    val settings: Flow<Settings> = context.dataStore.data.map { it.toSettings() }

    private fun Preferences.toSettings(): Settings {
        val peak = this[Keys.calPeak]
        val jerk = this[Keys.calJerk]
        return Settings(
            restSeconds = this[Keys.rest]?.let(Settings::clampRest) ?: Settings.DEFAULT_REST_SECONDS,
            targetReps = this[Keys.target]?.let(Settings::clampTarget) ?: Settings.DEFAULT_TARGET_REPS,
            mode = this[Keys.mode]?.let { runCatching { CountMode.valueOf(it) }.getOrNull() } ?: CountMode.MOTION,
            tapSensitivity = this[Keys.sensitivity]?.let { runCatching { TapSensitivity.valueOf(it) }.getOrNull() } ?: TapSensitivity.MEDIUM,
            repHaptics = this[Keys.repHaptics] ?: true,
            tapCalibration = if (peak != null && jerk != null) TapCalibration(peak, jerk) else null,
            notificationPermissionAsked = this[Keys.notifAsked] ?: false,
        )
    }

    suspend fun setRestSeconds(seconds: Int) = context.dataStore.edit {
        it[Keys.rest] = Settings.clampRest(seconds)
    }

    suspend fun setTargetReps(reps: Int) = context.dataStore.edit {
        it[Keys.target] = Settings.clampTarget(reps)
    }

    suspend fun setMode(mode: CountMode) = context.dataStore.edit { it[Keys.mode] = mode.name }

    suspend fun setTapSensitivity(s: TapSensitivity) = context.dataStore.edit { it[Keys.sensitivity] = s.name }

    suspend fun setRepHaptics(enabled: Boolean) = context.dataStore.edit { it[Keys.repHaptics] = enabled }

    suspend fun setTapCalibration(c: TapCalibration?) = context.dataStore.edit {
        if (c == null) {
            it.remove(Keys.calPeak); it.remove(Keys.calJerk)
        } else {
            it[Keys.calPeak] = c.peakThreshold; it[Keys.calJerk] = c.jerkThreshold
        }
    }

    suspend fun setNotificationPermissionAsked() = context.dataStore.edit { it[Keys.notifAsked] = true }
}
