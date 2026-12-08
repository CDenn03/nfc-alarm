package dev.cdenn.nearfield.pigeon

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import dev.cdenn.nearfield.alarm.AlarmScheduler
import dev.cdenn.nearfield.session.AlarmSessionRecord
import dev.cdenn.nearfield.sound.VibrationTester
import dev.cdenn.nearfield.session.AlarmSessionStore
import dev.cdenn.nearfield.alarm.AlarmStore
import dev.cdenn.nearfield.sound.SoundLibrary
import dev.cdenn.nearfield.alarm.Alarm
import java.time.LocalDate
import java.util.Calendar

class AlarmHostApiImpl(
    private val context: Context,
    private val launchSoundPicker: (callback: (Result<SoundSelection?>) -> Unit) -> Unit,
    private val requestNotificationPermission: (callback: (Result<Boolean>) -> Unit) -> Unit
) : AlarmHostApi {

    private val store = AlarmStore(context)
    private val sessions = AlarmSessionStore(context)
    private val scheduler = AlarmScheduler(context)
    private val sounds = SoundLibrary(context)
    private val vibrator = VibrationTester(context)

    override fun getAlarms(): List<AlarmDto> = store.getAll().map { it.toDto() }

    override fun upsertAlarm(alarm: AlarmDto) {
        val model = alarm.toModel().requireValidRecurrence()
        val previous = store.get(model.id)
        // Editing must cancel any pending snooze for this alarm safely.
        scheduler.cancelSnooze(model.id)
        if (sessions.getByAlarmId(model.id).any { it.state == AlarmSessionRecord.STATE_RINGING }) {
            throw IllegalStateException("Cannot edit an alarm while it is ringing")
        }
        sessions.clearAlarmSessions(model.id)
        store.put(model)
        if (model.enabled) {
            if (!scheduler.schedule(model)) {
                if (previous != null) store.put(previous) else store.remove(model.id)
                throw SecurityException(
                    "Exact alarm permission is required before this alarm can be scheduled"
                )
            }
        } else {
            scheduler.cancel(model.id)
        }
    }

    override fun deleteAlarm(id: String) {
        scheduler.cancelAll(id)
        sessions.clearAlarmSessions(id)
        store.remove(id)
    }

    override fun setEnabled(id: String, enabled: Boolean) {
        val existing = store.get(id) ?: return
        // Re-enabling clears a stale "off for today" so the switch is predictable.
        val updated = existing.copy(
            enabled = enabled,
            skipDateEpochDay = if (enabled) 0L else existing.skipDateEpochDay
        )
        if (!enabled) {
            store.put(updated)
            scheduler.cancelAll(id)
            sessions.clearAlarmSessions(id)
            return
        }
        scheduler.cancelSnooze(id)
        store.put(updated)
        if (!scheduler.schedule(updated)) {
            store.put(existing)
            throw SecurityException(
                "Exact alarm permission is required before this alarm can be scheduled"
            )
        }
    }

    override fun skipNextOccurrence(id: String) {
        val alarm = store.get(id) ?: return
        val nextTrigger = scheduler.nextTriggerMillis(alarm) ?: return
        val date = Calendar.getInstance().apply { timeInMillis = nextTrigger }
        val epochDay = LocalDate.of(
            date.get(Calendar.YEAR),
            date.get(Calendar.MONTH) + 1,
            date.get(Calendar.DAY_OF_MONTH)
        ).toEpochDay()

        val updated = alarm.copy(skipDateEpochDay = epochDay)
        store.put(updated)
        scheduler.schedule(updated)
    }

    override fun clearSkipNext(id: String) {
        val updated = (store.get(id) ?: return).copy(skipDateEpochDay = 0L)
        store.put(updated)
        scheduler.schedule(updated)
    }

    override fun nextTriggerEpochMillis(alarm: AlarmDto): Long {
        val model = alarm.toModel()
        if (!model.enabled) return 0L
        return scheduler.nextTriggerMillis(model) ?: 0L
    }

    override fun alarmsRequiringTag(uuid: String): List<TagDependencyDto> =
        store.alarmsRequiringTag(uuid).map {
            TagDependencyDto(alarmId = it.id, label = it.label)
        }

    override fun pickAlarmSound(callback: (Result<SoundSelection?>) -> Unit) = launchSoundPicker(callback)

    override fun displayNameForUri(uri: String): String? = queryDisplayName(Uri.parse(uri))

    override fun listSounds(): List<SoundItemDto> = sounds.list().map {
        SoundItemDto(uri = it.uri, title = it.title, kind = it.kind.toLong())
    }

    override fun previewSound(
        uri: String,
        volume: Double,
        startPosition: Double,
        endPosition: Double
    ) = sounds.preview(uri, volume, startPosition, endPosition)

    override fun setPreviewVolume(volume: Double) = sounds.setPreviewVolume(volume)

    override fun previewPlaybackFraction(): Double = sounds.previewPlaybackFraction()

    override fun stopSoundPreview() = sounds.stopPreview()

    override fun testVibration(patternCode: Long, intensity: Double) =
        vibrator.test(patternCode.toInt(), intensity)

    override fun stopVibration() = vibrator.stop()

    override fun canScheduleExactAlarms(): Boolean = scheduler.canScheduleExact()

    override fun canUseFullScreenIntent(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        return context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
    }

    override fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        startSettings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, withPackageUri = true)
    }

    override fun openFullScreenIntentSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        startSettings(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, withPackageUri = true)
    }

    override fun ensureNotificationPermission(callback: (Result<Boolean>) -> Unit) =
        requestNotificationPermission(callback)

    override fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    override fun ping(message: String): String = "pong:$message"

    private fun startSettings(action: String, withPackageUri: Boolean) {
        val intent = Intent(action).apply {
            if (withPackageUri) data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun queryDisplayName(uri: Uri): String? =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()

    private fun AlarmDto.toModel() = Alarm(
        id = id,
        hour = hour.toInt(),
        minute = minute.toInt(),
        repeatDays = repeatDays.filterNotNull(),
        enabled = enabled,
        soundUri = soundUri,
        soundVolume = soundVolume.coerceIn(0.0, 1.0),
        soundStartPosition = soundStartPosition.coerceIn(0.0, 1.0),
        soundEndPosition = soundEndPosition.coerceIn(0.0, 1.0),
        vibrate = vibrate,
        vibrationPattern = vibrationPattern.toInt()
            .coerceIn(Alarm.VIBRATION_STANDARD, Alarm.VIBRATION_PULSE),
        vibrationIntensity = vibrationIntensity.coerceIn(0.0, 1.0),
        label = label,
        requiredTagIds = requiredTagIds.filterNotNull(),
        dismissPolicy = dismissPolicy.toInt()
            .coerceIn(Alarm.DISMISS_STANDARD, Alarm.DISMISS_PUZZLE_ONLY),
        allowSnooze = allowSnooze,
        snoozeMinutes = snoozeMinutes.toInt(),
        recurrenceKind = recurrenceKind.toInt(),
        intervalWeeks = intervalWeeks.toInt().coerceAtLeast(1),
        nthOfMonth = nthOfMonth.toInt(),
        weekdayOfMonth = weekdayOfMonth.toInt().coerceIn(0, 6),
        dayOfMonth = dayOfMonth.toInt().coerceIn(1, 31),
        anchorEpochDay = anchorEpochDay,
        skipDateEpochDay = skipDateEpochDay
    )

    private fun Alarm.requireValidRecurrence(): Alarm {
        val needsWeekday =
            recurrenceKind == Alarm.KIND_WEEKLY || recurrenceKind == Alarm.KIND_EVERY_N_WEEKS
        if (needsWeekday && repeatDays.none { it }) {
            throw IllegalArgumentException("Select at least one weekday for this repeat rule")
        }
        return this
    }

    private fun Alarm.toDto() = AlarmDto(
        id = id,
        hour = hour.toLong(),
        minute = minute.toLong(),
        repeatDays = repeatDays,
        enabled = enabled,
        vibrate = vibrate,
        label = label,
        requiredTagIds = requiredTagIds,
        allowSnooze = allowSnooze,
        snoozeMinutes = snoozeMinutes.toLong(),
        recurrenceKind = recurrenceKind.toLong(),
        intervalWeeks = intervalWeeks.toLong(),
        nthOfMonth = nthOfMonth.toLong(),
        weekdayOfMonth = weekdayOfMonth.toLong(),
        dayOfMonth = dayOfMonth.toLong(),
        anchorEpochDay = anchorEpochDay,
        skipDateEpochDay = skipDateEpochDay,
        dismissPolicy = dismissPolicy.toLong(),
        soundVolume = soundVolume,
        soundStartPosition = soundStartPosition,
        soundEndPosition = soundEndPosition,
        vibrationPattern = vibrationPattern.toLong(),
        vibrationIntensity = vibrationIntensity,
        soundUri = soundUri
    )
}
