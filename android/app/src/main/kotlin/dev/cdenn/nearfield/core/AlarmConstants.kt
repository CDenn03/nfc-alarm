package dev.cdenn.nearfield.core

object AlarmConstants {
    const val CHANNEL_ID = "near_field_active"
    const val CHANNEL_NAME = "Active alarm"
    const val FOREGROUND_NOTIFICATION_ID = 42

    const val EXTRA_ALARM_ID = "extra_alarm_id"
    const val EXTRA_SESSION_ID = "extra_session_id"
    const val EXTRA_COMPLETION_METHOD = "extra_completion_method"
    const val EXTRA_IS_SNOOZE_FIRE = "extra_is_snooze_fire"

    const val ACTION_ALARM_FIRE = "dev.cdenn.nearfield.ACTION_ALARM_FIRE"
    const val ACTION_DISMISS = "dev.cdenn.nearfield.ACTION_DISMISS"
    const val ACTION_SNOOZE = "dev.cdenn.nearfield.ACTION_SNOOZE"
    const val ACTION_OPEN_ALARM = "dev.cdenn.nearfield.ACTION_OPEN_ALARM"

    const val CRESCENDO_SECONDS = 30

    /** Safety cap only; the alarm rings until dismissed. */
    const val WAKELOCK_TIMEOUT_MS = 60 * 60 * 1000L
}
