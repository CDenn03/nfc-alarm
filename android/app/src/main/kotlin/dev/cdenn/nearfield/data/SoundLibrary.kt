package dev.cdenn.nearfield.data

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log

data class SoundItem(val uri: String, val title: String, val kind: Int)

// System catalogue only — avoids READ_MEDIA_AUDIO; custom files use the document picker.
class SoundLibrary(context: Context) {

    private val appContext = context.applicationContext
    private var previewPlayer: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var clipWatch: Runnable? = null
    private var startFraction = 0.0
    private var endFraction = 1.0
    private var clipEndMs = -1

    fun list(): List<SoundItem> {
        val items = mutableListOf<SoundItem>()
        val seenUris = mutableSetOf<String>()

        TYPES.forEach { (ringtoneType, kind) ->
            runCatching {
                val manager = RingtoneManager(appContext).apply {
                    setType(ringtoneType)
                }
                manager.cursor?.use { cursor ->
                    for (position in 0 until cursor.count) {
                        if (!cursor.moveToPosition(position)) continue
                        // Read the title before getRingtoneUri, which repositions
                        // the cursor internally.
                        val title = cursor
                            .getString(RingtoneManager.TITLE_COLUMN_INDEX)
                            ?.takeIf { it.isNotBlank() }
                            ?: continue
                        val uri = manager.getRingtoneUri(position)?.toString() ?: continue
                        if (seenUris.add(uri)) items += SoundItem(uri, title, kind)
                    }
                }
            }.onFailure { e ->
                Log.w(TAG, "Failed to enumerate sounds for type $ringtoneType", e)
            }
        }
        return items
    }

    fun preview(
        uri: String,
        volume: Double = 1.0,
        startPosition: Double = 0.0,
        endPosition: Double = 1.0
    ) {
        stopPreview()
        val target = volume.coerceIn(0.0, 1.0).toFloat()
        startFraction = startPosition.coerceIn(0.0, 1.0)
        endFraction = endPosition.coerceIn(startFraction, 1.0).coerceAtLeast(startFraction + 0.01)
        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(appContext, Uri.parse(uri))
                isLooping = startFraction <= 0.0 && endFraction >= 1.0
                prepareAsync()
                setOnPreparedListener { mp ->
                    mp.setVolume(target, target)
                    applyClip(mp)
                    mp.start()
                    scheduleClipLoop(mp)
                    Log.d(TAG, "Preview started for: $uri volume=$target clip=$startFraction..$endFraction")
                }
                setOnErrorListener { _, what, extra ->
                    Log.e(TAG, "MediaPlayer error: what=$what, extra=$extra")
                    true
                }
            }
            previewPlayer = player
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start preview for: $uri", e)
        }
    }

    fun setPreviewVolume(volume: Double) {
        val target = volume.coerceIn(0.0, 1.0).toFloat()
        previewPlayer?.setVolume(target, target)
    }

    fun previewPlaybackFraction(): Double {
        val player = previewPlayer ?: return -1.0
        val duration = runCatching { player.duration }.getOrDefault(0)
        if (duration <= 0) return -1.0
        val position = runCatching { player.currentPosition }.getOrDefault(0)
        return (position.toDouble() / duration).coerceIn(0.0, 1.0)
    }

    fun stopPreview() {
        clipWatch?.let { handler.removeCallbacks(it) }
        clipWatch = null
        clipEndMs = -1
        previewPlayer?.let { player ->
            try {
                if (player.isPlaying) {
                    player.stop()
                }
                player.release()
                Log.d(TAG, "Preview stopped")
            } catch (e: Exception) {
                Log.w(TAG, "Error stopping preview", e)
            }
        }
        previewPlayer = null
    }

    private fun applyClip(mp: MediaPlayer) {
        val duration = mp.duration
        if (duration <= 0 || (startFraction <= 0.0 && endFraction >= 1.0)) {
            clipEndMs = -1
            return
        }
        val startMs = (duration * startFraction).toInt().coerceIn(0, duration - 1)
        clipEndMs = (duration * endFraction).toInt().coerceIn(startMs + 1, duration)
        runCatching { mp.seekTo(startMs) }
    }

    private fun scheduleClipLoop(mp: MediaPlayer) {
        if (clipEndMs <= 0) return
        val duration = mp.duration
        if (duration <= 0) return
        val startMs = (duration * startFraction).toInt().coerceIn(0, duration - 1)
        val watch = object : Runnable {
            override fun run() {
                val current = previewPlayer ?: return
                if (current.currentPosition >= clipEndMs - 40) {
                    runCatching { current.seekTo(startMs) }
                }
                handler.postDelayed(this, 200L)
            }
        }
        clipWatch = watch
        handler.post(watch)
    }

    private companion object {
        const val TAG = "SoundLibrary"
        val TYPES = listOf(
            RingtoneManager.TYPE_ALARM to 0,
            RingtoneManager.TYPE_NOTIFICATION to 1,
            RingtoneManager.TYPE_RINGTONE to 2
        )
    }
}
