package dev.cdenn.nearfield.core

/**
 * Pure session state for one ringing/snoozed alarm occurrence.
 *
 * Android-free so logic-tests can compile it. Persistence and the concurrent
 * queue live in [dev.cdenn.nearfield.data.AlarmSessionStore]; the ringing
 * Activity/Service must load from the store rather than inventing a
 * plain-dismiss UI when process state is empty.
 *
 * Concurrent strategy (documented + tested):
 * - At most one RINGING session is active.
 * - Additional fires are durable-queued (FIFO by trigger time).
 * - Completing or snoozing the active session promotes the next queued fire.
 * - Snooze resets NFC tap progress (existing product behaviour).
 */
data class AlarmSessionRecord(
    val sessionId: String,
    val alarmId: String,
    val label: String,
    val hour: Int,
    val minute: Int,
    val requiredTagIds: List<String>,
    val dismissPolicy: Int,
    val allowSnooze: Boolean,
    val snoozeMinutes: Int,
    val soundUri: String?,
    val soundVolume: Double,
    val soundStartPosition: Double,
    val soundEndPosition: Double,
    val vibrate: Boolean,
    val vibrationPattern: Int,
    val vibrationIntensity: Double,
    val isRecurring: Boolean,
    val state: String,
    val triggeredAt: Long,
    val tappedTagIds: List<String> = emptyList(),
    val fallbackAllowed: Boolean,
    val fallbackMethod: String? = null,
    val snoozeCount: Int = 0,
    val scheduledSnoozeAt: Long? = null,
    val completedAt: Long? = null,
    val completionMethod: String? = null
) {
    val requiresNfc: Boolean
        get() = dismissPolicy == POLICY_NFC_REQUIRED ||
            dismissPolicy == POLICY_NFC_WITH_PUZZLE

    val allowsPuzzle: Boolean
        get() = dismissPolicy == POLICY_NFC_WITH_PUZZLE ||
            dismissPolicy == POLICY_PUZZLE_ONLY

    val usesPuzzlePrimary: Boolean
        get() = dismissPolicy == POLICY_PUZZLE_ONLY

    val usesStandardDismiss: Boolean
        get() = dismissPolicy == POLICY_STANDARD

    fun tappedCount(): Int = tappedTagIds.size

    fun remainingTagIds(): List<String> =
        requiredTagIds.filter { it !in tappedTagIds.toSet() }

    fun isNfcComplete(): Boolean {
        if (!requiresNfc) return false
        if (requiredTagIds.isEmpty()) return false
        return tappedTagIds.toSet().containsAll(requiredTagIds)
    }

    /** Records a tap. Wrong tags leave the session unchanged. */
    fun withTap(uuid: String): Pair<AlarmSessionRecord, TapOutcome> {
        if (!requiresNfc) return this to TapOutcome.NOT_APPLICABLE
        if (uuid !in requiredTagIds) return this to TapOutcome.WRONG_TAG
        if (uuid in tappedTagIds) return this to TapOutcome.DUPLICATE
        val next = copy(tappedTagIds = tappedTagIds + uuid)
        return next to TapOutcome.ACCEPTED
    }

    fun withSnooze(nowMillis: Long, untilMillis: Long): AlarmSessionRecord =
        copy(
            state = STATE_SNOOZED,
            snoozeCount = snoozeCount + 1,
            scheduledSnoozeAt = untilMillis,
            tappedTagIds = emptyList(), // reset NFC progress on snooze
            fallbackMethod = null,
            completedAt = null,
            completionMethod = null
        )

    fun withResumeRinging(nowMillis: Long): AlarmSessionRecord =
        copy(
            state = STATE_RINGING,
            triggeredAt = nowMillis,
            scheduledSnoozeAt = null,
            tappedTagIds = emptyList()
        )

    fun withFallbackUsed(method: String = COMPLETION_PUZZLE): AlarmSessionRecord =
        copy(fallbackMethod = method)

    fun withCompleted(
        nowMillis: Long,
        method: String
    ): AlarmSessionRecord =
        copy(
            state = if (method == COMPLETION_SNOOZE) STATE_SNOOZED else STATE_COMPLETED,
            completedAt = nowMillis,
            completionMethod = method,
            fallbackMethod = if (method == COMPLETION_PUZZLE) COMPLETION_PUZZLE else fallbackMethod
        )

    fun resolutionMessage(nextOccurrenceMillis: Long? = null): String {
        return when (completionMethod) {
            COMPLETION_NFC -> {
                val n = tappedTagIds.size
                "Dismissed with $n NFC ${if (n == 1) "tag" else "tags"}"
            }
            COMPLETION_PUZZLE ->
                if (requiresNfc) "Dismissed with math fallback" else "Dismissed with math puzzle"
            COMPLETION_DISMISS -> "Alarm dismissed"
            COMPLETION_SNOOZE -> {
                val until = scheduledSnoozeAt
                if (until != null) "Snoozed until ${formatClock(until)}"
                else "Alarm snoozed"
            }
            else -> when {
                !isRecurring -> "One-time alarm completed"
                nextOccurrenceMillis != null ->
                    "Next occurrence: ${formatNextOccurrence(nextOccurrenceMillis)}"
                else -> "Alarm completed"
            }
        }
    }

    companion object {
        const val STATE_RINGING = "ringing"
        const val STATE_SNOOZED = "snoozed"
        const val STATE_DISMISSED = "dismissed"
        const val STATE_COMPLETED = "completed"
        const val STATE_FAILED = "failed"

        const val POLICY_STANDARD = 0
        const val POLICY_NFC_REQUIRED = 1
        const val POLICY_NFC_WITH_PUZZLE = 2
        const val POLICY_PUZZLE_ONLY = 3

        const val COMPLETION_NFC = "nfc"
        const val COMPLETION_PUZZLE = "puzzle"
        const val COMPLETION_DISMISS = "dismiss"
        const val COMPLETION_SNOOZE = "snooze"

        fun fromAlarmSnapshot(
            sessionId: String,
            alarmId: String,
            label: String,
            hour: Int,
            minute: Int,
            requiredTagIds: List<String>,
            dismissPolicy: Int,
            allowSnooze: Boolean,
            snoozeMinutes: Int,
            soundUri: String?,
            soundVolume: Double,
            soundStartPosition: Double,
            soundEndPosition: Double,
            vibrate: Boolean,
            vibrationPattern: Int,
            vibrationIntensity: Double,
            isRecurring: Boolean,
            triggeredAt: Long
        ): AlarmSessionRecord {
            val policy = normalizePolicy(dismissPolicy, requiredTagIds)
            return AlarmSessionRecord(
                sessionId = sessionId,
                alarmId = alarmId,
                label = label,
                hour = hour,
                minute = minute,
                requiredTagIds = if (policy == POLICY_STANDARD || policy == POLICY_PUZZLE_ONLY) {
                    emptyList()
                } else {
                    requiredTagIds
                },
                dismissPolicy = policy,
                allowSnooze = allowSnooze,
                snoozeMinutes = snoozeMinutes,
                soundUri = soundUri,
                soundVolume = soundVolume,
                soundStartPosition = soundStartPosition,
                soundEndPosition = soundEndPosition,
                vibrate = vibrate,
                vibrationPattern = vibrationPattern,
                vibrationIntensity = vibrationIntensity,
                isRecurring = isRecurring,
                state = STATE_RINGING,
                triggeredAt = triggeredAt,
                fallbackAllowed = policy == POLICY_NFC_WITH_PUZZLE || policy == POLICY_PUZZLE_ONLY
            )
        }

        fun normalizePolicy(policy: Int, requiredTagIds: List<String>): Int =
            when (policy) {
                POLICY_STANDARD, POLICY_NFC_REQUIRED, POLICY_NFC_WITH_PUZZLE, POLICY_PUZZLE_ONLY -> policy
                else -> if (requiredTagIds.isEmpty()) POLICY_STANDARD else POLICY_NFC_WITH_PUZZLE
            }

        private fun formatClock(epochMillis: Long): String {
            val totalMinutes = ((epochMillis / 60_000L) % (24L * 60L)).toInt()
            // Wall-clock formatting for messages is done by callers with Calendar when
            // available; this UTC-minute fallback keeps pure tests deterministic.
            val hour = (totalMinutes / 60) % 24
            val minute = totalMinutes % 60
            return "%02d:%02d".format(hour, minute)
        }

        private fun formatNextOccurrence(epochMillis: Long): String =
            formatClock(epochMillis)
    }
}

enum class TapOutcome {
    ACCEPTED,
    DUPLICATE,
    WRONG_TAG,
    NOT_APPLICABLE
}

/**
 * Process-wide cache of the active session. Survives Activity recreation only;
 * [dev.cdenn.nearfield.data.AlarmSessionStore] is the durable source of truth.
 */
object AlarmSession {

    @Volatile
    var current: AlarmSessionRecord? = null
        private set

    val alarmId: String?
        get() = current?.alarmId

    val requiredTagIds: List<String>
        get() = current?.requiredTagIds ?: emptyList()

    val dismissPolicy: Int
        get() = current?.dismissPolicy ?: AlarmSessionRecord.POLICY_STANDARD

    fun begin(record: AlarmSessionRecord) {
        current = record
    }

    fun restore(record: AlarmSessionRecord?) {
        current = record
    }

    fun clear() {
        current = null
    }

    fun update(transform: (AlarmSessionRecord) -> AlarmSessionRecord): AlarmSessionRecord? {
        val existing = current ?: return null
        val next = transform(existing)
        current = next
        return next
    }

    fun tap(uuid: String): TapOutcome {
        val existing = current ?: return TapOutcome.NOT_APPLICABLE
        val (next, outcome) = existing.withTap(uuid)
        current = next
        return outcome
    }

    fun tappedCount(): Int = current?.tappedCount() ?: 0

    fun remaining(): List<String> = current?.remainingTagIds() ?: emptyList()

    fun isComplete(): Boolean = current?.isNfcComplete() == true

    // ---- Compatibility helpers used by older tests ----

    fun begin(id: String?, required: List<String>) {
        if (id == null) {
            clear()
            return
        }
        current = AlarmSessionRecord.fromAlarmSnapshot(
            sessionId = "legacy-$id",
            alarmId = id,
            label = "Alarm",
            hour = 0,
            minute = 0,
            requiredTagIds = required,
            dismissPolicy = if (required.isEmpty()) {
                AlarmSessionRecord.POLICY_STANDARD
            } else {
                AlarmSessionRecord.POLICY_NFC_WITH_PUZZLE
            },
            allowSnooze = true,
            snoozeMinutes = 5,
            soundUri = null,
            soundVolume = 1.0,
            soundStartPosition = 0.0,
            soundEndPosition = 1.0,
            vibrate = true,
            vibrationPattern = 0,
            vibrationIntensity = 1.0,
            isRecurring = false,
            triggeredAt = 0L
        )
    }
}
