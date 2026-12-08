package dev.cdenn.nearfield.core

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Plays the alarm sound on the ALARM stream and ramps player volume from 0 to
 * the configured [targetVolume] over [AlarmConstants.CRESCENDO_SECONDS]. Never
 * touches the system alarm-stream volume.
 *
 * Optional [startPosition]/[endPosition] (0..1 of duration) clip the looped
 * region when duration metadata is available.
 */
class AlarmAudioPlayer(private val context: Context) {

    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var step = 0
    private var crescendoSeconds = AlarmConstants.CRESCENDO_SECONDS
    private var usedFallback = false
    private var targetVolume = 1f
    private var startFraction = 0.0
    private var endFraction = 1.0
    private var clipEndMs: Int = -1

    fun start(
        soundUri: String?,
        crescendoSeconds: Int = AlarmConstants.CRESCENDO_SECONDS,
        volume: Double = 1.0,
        startPosition: Double = 0.0,
        endPosition: Double = 1.0
    ) {
        this.crescendoSeconds = crescendoSeconds.coerceAtLeast(1)
        this.targetVolume = volume.coerceIn(0.0, 1.0).toFloat()
        this.startFraction = startPosition.coerceIn(0.0, 1.0)
        this.endFraction = endPosition.coerceIn(startFraction, 1.0)
        val uri = soundUri?.let(Uri::parse) ?: defaultAlarmUri()
        prepareAndPlay(uri)
    }

    private fun prepareAndPlay(uri: Uri) {
        releasePlayer()
        player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            isLooping = true
            setVolume(0f, 0f)
            setOnPreparedListener { mp ->
                applyClip(mp)
                mp.start()
                startRamp()
                scheduleClipLoop(mp)
            }
            setOnErrorListener { _, what, extra ->
                Log.e(TAG, "MediaPlayer error what=$what extra=$extra (uri=$uri)")
                fallbackToDefault()
                true
            }
            try {
                setDataSource(context, uri)
                prepareAsync()
            } catch (t: Throwable) {
                Log.e(TAG, "setDataSource failed for $uri", t)
                fallbackToDefault()
            }
        }
    }

    private fun applyClip(mp: MediaPlayer) {
        val duration = mp.duration
        if (duration <= 0) {
            clipEndMs = -1
            return
        }
        val startMs = (duration * startFraction).toInt().coerceIn(0, duration - 1)
        clipEndMs = (duration * endFraction).toInt().coerceIn(startMs + 1, duration)
        runCatching { mp.seekTo(startMs) }
    }

    private fun scheduleClipLoop(mp: MediaPlayer) {
        if (clipEndMs <= 0 || startFraction <= 0.0 && endFraction >= 1.0) return
        val duration = mp.duration
        if (duration <= 0) return
        val startMs = (duration * startFraction).toInt().coerceIn(0, duration - 1)
        val watch = object : Runnable {
            override fun run() {
                val current = player ?: return
                if (current.currentPosition >= clipEndMs - 40) {
                    runCatching { current.seekTo(startMs) }
                }
                handler.postDelayed(this, 200L)
            }
        }
        handler.post(watch)
    }

    private fun fallbackToDefault() {
        if (usedFallback) return
        usedFallback = true
        Log.w(TAG, "Falling back to default alarm ringtone")
        handler.post { runCatching { prepareAndPlay(defaultAlarmUri()) } }
    }

    private fun startRamp() {
        step = 0
        val ramp = object : Runnable {
            override fun run() {
                val fraction = (step.toFloat() / crescendoSeconds).coerceIn(0f, 1f)
                val v = targetVolume * fraction
                player?.setVolume(v, v)
                if (step < crescendoSeconds) {
                    step++
                    handler.postDelayed(this, 1000L)
                }
            }
        }
        handler.post(ramp)
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        releasePlayer()
    }

    private fun releasePlayer() {
        player?.let {
            runCatching { if (it.isPlaying) it.stop() }
            runCatching { it.reset() }
            runCatching { it.release() }
        }
        player = null
    }

    private fun defaultAlarmUri(): Uri =
        RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)

    private companion object {
        const val TAG = "AlarmAudioPlayer"
    }
}
