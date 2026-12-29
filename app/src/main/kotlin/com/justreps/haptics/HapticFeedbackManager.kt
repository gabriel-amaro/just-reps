package com.justreps.haptics

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.justreps.session.Haptics

/**
 * Four distinct patterns: a discreet tick per rep, a quick rising triple when the set reaches its
 * target, a double pulse when a set ends, and a long, strong pattern when rest is over (the one
 * moment the user must notice).
 */
class HapticFeedbackManager(context: Context) : Haptics {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val amplitude: Boolean get() = vibrator?.hasAmplitudeControl() == true

    override fun rep(): Long {
        val ms = 30L
        play(VibrationEffect.createOneShot(ms, if (amplitude) 150 else VibrationEffect.DEFAULT_AMPLITUDE), alarm = false)
        return ms
    }

    override fun targetReached(): Long {
        val timings = longArrayOf(0, 45, 60, 45, 60, 110)
        play(waveform(timings, intArrayOf(0, 140, 0, 200, 0, 255)), alarm = true)
        return timings.sum()
    }

    override fun setEnded(): Long {
        val timings = longArrayOf(0, 70, 90, 70)
        play(waveform(timings, intArrayOf(0, 200, 0, 200)), alarm = true)
        return timings.sum()
    }

    override fun restComplete(): Long {
        val timings = longArrayOf(0, 350, 150, 350, 150, 600)
        play(waveform(timings, intArrayOf(0, 255, 0, 255, 0, 255)), alarm = true)
        return timings.sum()
    }

    private fun waveform(timings: LongArray, amps: IntArray): VibrationEffect =
        if (amplitude) VibrationEffect.createWaveform(timings, amps, -1) else VibrationEffect.createWaveform(timings, -1)

    private fun play(effect: VibrationEffect, alarm: Boolean) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val usage = if (alarm) VibrationAttributes.USAGE_ALARM else VibrationAttributes.USAGE_HARDWARE_FEEDBACK
            v.vibrate(effect, VibrationAttributes.createForUsage(usage))
        } else {
            v.vibrate(effect)
        }
    }
}
