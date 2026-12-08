package dev.cdenn.nearfield.data

import android.content.Context
import dev.cdenn.nearfield.core.AlarmSession
import dev.cdenn.nearfield.core.AlarmSessionRecord
import dev.cdenn.nearfield.model.Alarm
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

// Concurrent: one active ringing session; extra fires FIFO-queued until dismiss/snooze.
class AlarmSessionStore(context: Context) {

    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val lock = Any()

    fun createRingingSession(alarm: Alarm, triggeredAt: Long = System.currentTimeMillis()): AlarmSessionRecord {
        val record = snapshotFromAlarm(alarm, triggeredAt)
        return activate(record)
    }

    fun snapshotFromAlarm(alarm: Alarm, triggeredAt: Long = System.currentTimeMillis()): AlarmSessionRecord =
        AlarmSessionRecord.fromAlarmSnapshot(
            sessionId = UUID.randomUUID().toString(),
            alarmId = alarm.id,
            label = alarm.label,
            hour = alarm.hour,
            minute = alarm.minute,
            requiredTagIds = alarm.requiredTagIds,
            dismissPolicy = alarm.dismissPolicy,
            allowSnooze = alarm.allowSnooze,
            snoozeMinutes = alarm.snoozeMinutes,
            soundUri = alarm.soundUri,
            soundVolume = alarm.soundVolume,
            soundStartPosition = alarm.soundStartPosition,
            soundEndPosition = alarm.soundEndPosition,
            vibrate = alarm.vibrate,
            vibrationPattern = alarm.vibrationPattern,
            vibrationIntensity = alarm.vibrationIntensity,
            isRecurring = alarm.isRecurring,
            triggeredAt = triggeredAt
        )

    fun activate(record: AlarmSessionRecord): AlarmSessionRecord = synchronized(lock) {
        val ringing = record.copy(
            state = AlarmSessionRecord.STATE_RINGING,
            scheduledSnoozeAt = null
        )
        putSession(ringing)
        setActiveSessionId(ringing.sessionId)
        val queue = queuedSessionIds().filter { it != ringing.sessionId }
        setQueuedSessionIds(queue)
        AlarmSession.begin(ringing)
        ringing
    }

    fun enqueueFire(alarm: Alarm, triggeredAt: Long = System.currentTimeMillis()): AlarmSessionRecord {
        val record = snapshotFromAlarm(alarm, triggeredAt)
        return enqueueSession(record)
    }

    fun getActive(): AlarmSessionRecord? = synchronized(lock) {
        val id = activeSessionId() ?: return null
        getSession(id)
    }

    fun getSession(sessionId: String): AlarmSessionRecord? = synchronized(lock) {
        sessions().firstOrNull { it.sessionId == sessionId }
    }

    fun getByAlarmId(alarmId: String): List<AlarmSessionRecord> = synchronized(lock) {
        sessions().filter { it.alarmId == alarmId }
    }

    fun save(record: AlarmSessionRecord) = synchronized(lock) {
        putSession(record)
        if (activeSessionId() == record.sessionId) {
            AlarmSession.restore(record)
        }
    }

    fun restoreActiveIntoMemory(): AlarmSessionRecord? = synchronized(lock) {
        val active = getActiveUnlocked()
        AlarmSession.restore(active)
        active
    }

    fun markCompleted(record: AlarmSessionRecord): AlarmSessionRecord = synchronized(lock) {
        putSession(record)
        if (activeSessionId() == record.sessionId) {
            setActiveSessionId(null)
            AlarmSession.clear()
        }
        val queue = queuedSessionIds().filter { it != record.sessionId }
        setQueuedSessionIds(queue)
        record
    }

    fun markSnoozed(record: AlarmSessionRecord): AlarmSessionRecord = synchronized(lock) {
        val snoozed = record.copy(state = AlarmSessionRecord.STATE_SNOOZED)
        putSession(snoozed)
        if (activeSessionId() == snoozed.sessionId) {
            setActiveSessionId(null)
            AlarmSession.clear()
        }
        snoozed
    }

    fun promoteNextQueued(): AlarmSessionRecord? = synchronized(lock) {
        val queue = queuedSessionIds().toMutableList()
        while (queue.isNotEmpty()) {
            val nextId = queue.removeAt(0)
            setQueuedSessionIds(queue)
            val next = getSessionUnlocked(nextId) ?: continue
            if (next.state == AlarmSessionRecord.STATE_COMPLETED ||
                next.state == AlarmSessionRecord.STATE_DISMISSED
            ) {
                continue
            }
            val ringing = next.copy(
                state = AlarmSessionRecord.STATE_RINGING,
                scheduledSnoozeAt = null
            )
            putSession(ringing)
            setActiveSessionId(ringing.sessionId)
            AlarmSession.begin(ringing)
            return ringing
        }
        setActiveSessionId(null)
        AlarmSession.clear()
        null
    }

    fun clearAlarmSessions(alarmId: String) = synchronized(lock) {
        val remaining = sessions().filter { it.alarmId != alarmId }
        persistSessions(remaining)
        val active = activeSessionId()
        if (active != null && remaining.none { it.sessionId == active }) {
            setActiveSessionId(null)
            AlarmSession.clear()
        }
        setQueuedSessionIds(queuedSessionIds().filter { id ->
            remaining.any { it.sessionId == id }
        })
    }

    fun hasActiveOrSnoozedFor(alarmId: String): Boolean = synchronized(lock) {
        sessions().any {
            it.alarmId == alarmId &&
                (it.state == AlarmSessionRecord.STATE_RINGING ||
                    it.state == AlarmSessionRecord.STATE_SNOOZED)
        }
    }

    fun hasSnoozedFor(alarmId: String): Boolean = synchronized(lock) {
        sessions().any {
            it.alarmId == alarmId && it.state == AlarmSessionRecord.STATE_SNOOZED
        }
    }

    fun allSnoozed(): List<AlarmSessionRecord> = synchronized(lock) {
        sessions().filter { it.state == AlarmSessionRecord.STATE_SNOOZED }
    }

    fun completeOtherOpenSessions(alarmId: String, keepSessionId: String) = synchronized(lock) {
        completeOtherOpenSessionsUnlocked(alarmId, keepSessionId)
    }

    fun enqueueSession(record: AlarmSessionRecord): AlarmSessionRecord {
        val ringing = record.copy(
            state = AlarmSessionRecord.STATE_RINGING,
            scheduledSnoozeAt = null
        )
        synchronized(lock) {
            completeOtherOpenSessionsUnlocked(ringing.alarmId, ringing.sessionId)
            putSession(ringing)
            val queue = queuedSessionIds().toMutableList()
            if (ringing.sessionId !in queue) queue.add(ringing.sessionId)
            setQueuedSessionIds(queue)
        }
        return ringing
    }

    fun queuedSessionIds(): List<String> {
        val raw = prefs.getString(KEY_QUEUE, null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optString(it, null) }
    }

    private fun getActiveUnlocked(): AlarmSessionRecord? {
        val id = activeSessionId() ?: return null
        return getSessionUnlocked(id)
    }

    private fun getSessionUnlocked(sessionId: String): AlarmSessionRecord? =
        sessions().firstOrNull { it.sessionId == sessionId }

    private fun completeOtherOpenSessionsUnlocked(alarmId: String, keepSessionId: String) {
        sessions()
            .filter {
                it.alarmId == alarmId &&
                    it.sessionId != keepSessionId &&
                    (it.state == AlarmSessionRecord.STATE_RINGING ||
                        it.state == AlarmSessionRecord.STATE_SNOOZED)
            }
            .forEach { open ->
                putSession(
                    open.copy(
                        state = AlarmSessionRecord.STATE_COMPLETED,
                        completedAt = System.currentTimeMillis(),
                        completionMethod = AlarmSessionRecord.COMPLETION_DISMISS,
                        scheduledSnoozeAt = null
                    )
                )
            }
    }

    private fun sessions(): List<AlarmSessionRecord> {
        val raw = prefs.getString(KEY_SESSIONS, null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { index ->
            runCatching { fromJson(arr.getJSONObject(index)) }.getOrNull()
        }
    }

    private fun putSession(record: AlarmSessionRecord) {
        val list = sessions().filter { it.sessionId != record.sessionId } + record
        persistSessions(list)
    }

    private fun persistSessions(list: List<AlarmSessionRecord>) {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        prefs.edit().putString(KEY_SESSIONS, arr.toString()).apply()
    }

    private fun activeSessionId(): String? =
        prefs.getString(KEY_ACTIVE, null)?.takeIf { it.isNotBlank() }

    private fun setActiveSessionId(id: String?) {
        prefs.edit().putString(KEY_ACTIVE, id).apply()
    }

    private fun setQueuedSessionIds(ids: List<String>) {
        val arr = JSONArray()
        ids.forEach { arr.put(it) }
        prefs.edit().putString(KEY_QUEUE, arr.toString()).apply()
    }

    private fun toJson(s: AlarmSessionRecord) = JSONObject().apply {
        put("sessionId", s.sessionId)
        put("alarmId", s.alarmId)
        put("label", s.label)
        put("hour", s.hour)
        put("minute", s.minute)
        put("requiredTagIds", JSONArray(s.requiredTagIds))
        put("dismissPolicy", s.dismissPolicy)
        put("allowSnooze", s.allowSnooze)
        put("snoozeMinutes", s.snoozeMinutes)
        put("soundUri", s.soundUri ?: JSONObject.NULL)
        put("soundVolume", s.soundVolume)
        put("soundStartPosition", s.soundStartPosition)
        put("soundEndPosition", s.soundEndPosition)
        put("vibrate", s.vibrate)
        put("vibrationPattern", s.vibrationPattern)
        put("vibrationIntensity", s.vibrationIntensity)
        put("isRecurring", s.isRecurring)
        put("state", s.state)
        put("triggeredAt", s.triggeredAt)
        put("tappedTagIds", JSONArray(s.tappedTagIds))
        put("fallbackAllowed", s.fallbackAllowed)
        put("fallbackMethod", s.fallbackMethod ?: JSONObject.NULL)
        put("snoozeCount", s.snoozeCount)
        put("scheduledSnoozeAt", s.scheduledSnoozeAt ?: JSONObject.NULL)
        put("completedAt", s.completedAt ?: JSONObject.NULL)
        put("completionMethod", s.completionMethod ?: JSONObject.NULL)
    }

    private fun fromJson(o: JSONObject): AlarmSessionRecord {
        fun stringList(key: String): List<String> {
            val ja = o.optJSONArray(key) ?: return emptyList()
            return (0 until ja.length()).mapNotNull { ja.optString(it, null) }
        }
        return AlarmSessionRecord(
            sessionId = o.getString("sessionId"),
            alarmId = o.getString("alarmId"),
            label = o.optString("label", "Alarm"),
            hour = o.optInt("hour", 0),
            minute = o.optInt("minute", 0),
            requiredTagIds = stringList("requiredTagIds"),
            dismissPolicy = o.optInt("dismissPolicy", AlarmSessionRecord.POLICY_STANDARD),
            allowSnooze = o.optBoolean("allowSnooze", true),
            snoozeMinutes = o.optInt("snoozeMinutes", 5),
            soundUri = o.nullableString("soundUri"),
            soundVolume = o.optDouble("soundVolume", 1.0),
            soundStartPosition = o.optDouble("soundStartPosition", 0.0),
            soundEndPosition = o.optDouble("soundEndPosition", 1.0),
            vibrate = o.optBoolean("vibrate", true),
            vibrationPattern = o.optInt("vibrationPattern", 0),
            vibrationIntensity = o.optDouble("vibrationIntensity", 1.0),
            isRecurring = o.optBoolean("isRecurring", false),
            state = o.optString("state", AlarmSessionRecord.STATE_RINGING),
            triggeredAt = o.optLong("triggeredAt", 0L),
            tappedTagIds = stringList("tappedTagIds"),
            fallbackAllowed = o.optBoolean("fallbackAllowed", false),
            fallbackMethod = o.nullableString("fallbackMethod"),
            snoozeCount = o.optInt("snoozeCount", 0),
            scheduledSnoozeAt = if (o.isNull("scheduledSnoozeAt")) null else o.optLong("scheduledSnoozeAt"),
            completedAt = if (o.isNull("completedAt")) null else o.optLong("completedAt"),
            completionMethod = o.nullableString("completionMethod")
        )
    }

    private companion object {
        const val PREFS = "near_field_sessions"
        const val KEY_SESSIONS = "sessions_json"
        const val KEY_ACTIVE = "active_session_id"
        const val KEY_QUEUE = "queued_session_ids"

        fun JSONObject.nullableString(key: String): String? =
            if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }
    }
}
