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

/** User settings. Rest and mode are remembered so the next workout starts with one tap. */
data class Settings(
    val restSeconds: Int = 90,
    val mode: CountMode = CountMode.MOTION,
    val tapSensitivity: TapSensitivity = TapSensitivity.MEDIUM,
    val repHaptics: Boolean = true,
    val tapCalibration: TapCalibration? = null,
    val notificationPermissionAsked: Boolean = false,
) {
    companion object {
        val REST_PRESETS = listOf(30, 45, 60, 90, 120, 180)
        const val CUSTOM_MIN = 10
        const val CUSTOM_MAX = 600
        const val CUSTOM_STEP = 5
    }
}

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val rest = intPreferencesKey("rest_seconds")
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
            restSeconds = this[Keys.rest] ?: 90,
            mode = this[Keys.mode]?.let { runCatching { CountMode.valueOf(it) }.getOrNull() } ?: CountMode.MOTION,
            tapSensitivity = this[Keys.sensitivity]?.let { runCatching { TapSensitivity.valueOf(it) }.getOrNull() } ?: TapSensitivity.MEDIUM,
            repHaptics = this[Keys.repHaptics] ?: true,
            tapCalibration = if (peak != null && jerk != null) TapCalibration(peak, jerk) else null,
            notificationPermissionAsked = this[Keys.notifAsked] ?: false,
        )
    }

    suspend fun setRestSeconds(seconds: Int) = context.dataStore.edit {
        it[Keys.rest] = seconds.coerceIn(Settings.CUSTOM_MIN, Settings.CUSTOM_MAX)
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
