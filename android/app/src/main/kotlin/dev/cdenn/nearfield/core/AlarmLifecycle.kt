package dev.cdenn.nearfield.core

/**
 * Pure lifecycle helpers for scheduling / completion / concurrent fires.
 * Android-free for the logic-tests harness.
 */
object AlarmLifecycle {

    /**
     * One-time (and other non-recurring) alarms must not be re-armed after the
     * occurrence is resolved. Recurring alarms stay enabled.
     */
    fun shouldDisableAfterCompletion(isRecurring: Boolean): Boolean = !isRecurring

    /**
     * Boot / timezone reschedule should only arm enabled alarms that are not
     * already represented by an in-progress snoozed session (those restore via
     * the session store).
     */
    fun shouldScheduleOnBoot(
        enabled: Boolean,
        hasActiveOrSnoozedSession: Boolean
    ): Boolean = enabled && !hasActiveOrSnoozedSession

    /**
     * A fire broadcast for an unknown / deleted alarm must not invent a
     * plain-dismiss phantom session.
     */
    fun shouldStartSessionForFire(alarmExists: Boolean): Boolean = alarmExists

    /**
     * Concurrent strategy: keep the current ringing session; durable-queue the
     * new fire. Never overwrite active session state with another alarm.
     */
    fun shouldQueueIncomingFire(
        hasActiveRingingSession: Boolean,
        incomingAlarmId: String,
        activeAlarmId: String?
    ): Boolean {
        if (!hasActiveRingingSession) return false
        // Same alarm re-delivery while ringing: ignore / don't duplicate queue.
        if (incomingAlarmId == activeAlarmId) return false
        return true
    }

    /** Snooze always clears NFC tap progress. */
    fun snoozeResetsTagProgress(): Boolean = true

    fun puzzleAvailable(policy: Int, nfcHardwareReady: Boolean): Boolean =
        when (policy) {
            AlarmSessionRecord.POLICY_PUZZLE_ONLY -> true
            AlarmSessionRecord.POLICY_NFC_WITH_PUZZLE -> true
            AlarmSessionRecord.POLICY_NFC_REQUIRED -> !nfcHardwareReady // hardware failure escape
            else -> false
        }

    /**
     * NFC-only alarms normally have no puzzle. If NFC hardware is missing or
     * disabled at ring time, expose puzzle so the user is not dead-ended.
     */
    fun forceFallbackForNfcFailure(policy: Int, nfcAvailable: Boolean): Boolean =
        policy == AlarmSessionRecord.POLICY_NFC_REQUIRED && !nfcAvailable
}
