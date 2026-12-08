package dev.cdenn.nearfield.model

data class Alarm(
    val id: String,
    val hour: Int,
    val minute: Int,
    val repeatDays: List<Boolean> = List(7) { false },
    val enabled: Boolean = true,
    val soundUri: String? = null,
    val soundVolume: Double = 1.0,
    val soundStartPosition: Double = 0.0,
    val soundEndPosition: Double = 1.0,
    val vibrate: Boolean = true,
    val vibrationPattern: Int = VIBRATION_STANDARD,
    val vibrationIntensity: Double = 1.0,
    val label: String = "Alarm",
    val requiredTagIds: List<String> = emptyList(),
    val dismissPolicy: Int = DISMISS_STANDARD,
    val allowSnooze: Boolean = true,
    val snoozeMinutes: Int = 5,
    val recurrenceKind: Int = KIND_WEEKLY,
    val intervalWeeks: Int = 1,
    val nthOfMonth: Int = 1,
    val weekdayOfMonth: Int = 0,
    val dayOfMonth: Int = 1,
    val anchorEpochDay: Long = 0L,
    // Enabled alarm; only the occurrence on this local epoch day is suppressed.
    val skipDateEpochDay: Long = 0L
) {
    val isRecurring: Boolean
        get() = when (recurrenceKind) {
            KIND_WEEKLY, KIND_EVERY_N_WEEKS -> repeatDays.any { it }
            KIND_MONTHLY_NTH_WEEKDAY, KIND_MONTHLY_DAY_OF_MONTH -> true
            else -> false
        }

    val requiresNfc: Boolean
        get() = dismissPolicy == DISMISS_NFC_REQUIRED ||
            dismissPolicy == DISMISS_NFC_WITH_PUZZLE

    val allowsPuzzleFallback: Boolean
        get() = dismissPolicy == DISMISS_NFC_WITH_PUZZLE

    val usesPuzzlePrimary: Boolean
        get() = dismissPolicy == DISMISS_PUZZLE_ONLY

    init {
        require(repeatDays.size == 7) { "repeatDays must have exactly 7 entries (Mon..Sun)" }
        require(hour in 0..23) { "hour out of range: $hour" }
        require(minute in 0..59) { "minute out of range: $minute" }
    }

    companion object {
        const val KIND_ONCE = 0
        const val KIND_WEEKLY = 1
        const val KIND_EVERY_N_WEEKS = 2
        const val KIND_MONTHLY_NTH_WEEKDAY = 3
        const val KIND_MONTHLY_DAY_OF_MONTH = 4

        const val LAST_WEEK_OF_MONTH = -1

        const val DISMISS_STANDARD = 0
        const val DISMISS_NFC_REQUIRED = 1
        const val DISMISS_NFC_WITH_PUZZLE = 2
        const val DISMISS_PUZZLE_ONLY = 3

        const val VIBRATION_STANDARD = 0
        const val VIBRATION_GENTLE = 1
        const val VIBRATION_URGENT = 2
        const val VIBRATION_HEARTBEAT = 3
        const val VIBRATION_CRESCENDO = 4
        const val VIBRATION_PULSE = 5

        /**
         * Infer a policy for legacy rows that only had [requiredTagIds].
         * Non-empty tags previously always offered the puzzle button.
         */
        fun legacyDismissPolicy(requiredTagIds: List<String>): Int =
            if (requiredTagIds.isEmpty()) DISMISS_STANDARD else DISMISS_NFC_WITH_PUZZLE
    }
}
