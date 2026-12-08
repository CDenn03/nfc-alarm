package dev.cdenn.nearfield.core

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import dev.cdenn.nearfield.model.Alarm

/**
 * Repeating vibration for the active alarm, using the configured pattern and
 * intensity. minSdk 26 guarantees VibrationEffect; VibratorManager on API 31+.
 */
class AlarmVibrator(context: Context) {

    private val vibrator: Vibrator =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            manager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }

    fun start(patternCode: Int = Alarm.VIBRATION_STANDARD, intensity: Double = 1.0) {
        if (!vibrator.hasVibrator()) return
        val timings = timingsFor(patternCode)
        val amplitudes = amplitudesFor(timings, intensity.coerceIn(0.0, 1.0))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && vibrator.hasAmplitudeControl()) {
            vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, /* repeat = */ 0))
        } else {
            vibrator.vibrate(VibrationEffect.createWaveform(timings, /* repeat = */ 0))
        }
    }

    fun stop() = vibrator.cancel()

    companion object {
        fun timingsFor(patternCode: Int): LongArray = when (patternCode) {
            Alarm.VIBRATION_GENTLE -> longArrayOf(0, 200, 400)
            Alarm.VIBRATION_URGENT -> longArrayOf(0, 800, 200)
            Alarm.VIBRATION_HEARTBEAT -> longArrayOf(0, 150, 150, 150, 600)
            Alarm.VIBRATION_CRESCENDO -> longArrayOf(0, 120, 280, 200, 260, 320, 220, 450, 180)
            Alarm.VIBRATION_PULSE -> longArrayOf(0, 300, 200, 300, 200, 300, 500)
            else -> longArrayOf(0, 500, 500) // standard
        }

        fun amplitudesFor(timings: LongArray, intensity: Double): IntArray {
            val peak = (255 * intensity).toInt().coerceIn(1, 255)
            return IntArray(timings.size) { index ->
                if (index == 0 || timings[index] == 0L) 0
                else if (index % 2 == 1) peak else 0
            }
        }
    }
}
