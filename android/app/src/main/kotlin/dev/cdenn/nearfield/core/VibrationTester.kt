package dev.cdenn.nearfield.core

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

/**
 * Vibration testing for the alarm editor preview. Uses the same patterns as
 * [AlarmVibrator] so preview matches ringing.
 */
class VibrationTester(context: Context) {

    private val vibrator: Vibrator =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            manager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }

    fun test(patternCode: Int, intensity: Double = 1.0) {
        if (!vibrator.hasVibrator()) {
            Log.w(TAG, "Device has no vibrator")
            return
        }

        stop()

        val timings = AlarmVibrator.timingsFor(patternCode)
        val amplitudes = AlarmVibrator.amplitudesFor(timings, intensity)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && vibrator.hasAmplitudeControl()) {
                vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, 0))
            } else {
                vibrator.vibrate(VibrationEffect.createWaveform(timings, 0))
            }
            Log.d(TAG, "Started test vibration pattern=$patternCode intensity=$intensity")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start vibration", e)
        }
    }

    fun stop() {
        try {
            vibrator.cancel()
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping vibration", e)
        }
    }

    private companion object {
        const val TAG = "VibrationTester"
    }
}
