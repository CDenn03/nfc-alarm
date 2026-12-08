package dev.cdenn.nearfield.alarm

import dev.cdenn.nearfield.session.AlarmSessionRecord

object AlarmLifecycle {

    fun shouldDisableAfterCompletion(isRecurring: Boolean): Boolean = !isRecurring

    // Skip only while a snooze PI owns the near-term fire; ringing must not block
    // re-arming (AlarmManager is empty after reboot).
    fun shouldScheduleOnBoot(
        enabled: Boolean,
        hasSnoozedSession: Boolean
    ): Boolean = enabled && !hasSnoozedSession

    fun shouldRearmRecurringAfterDismiss(isRecurring: Boolean, stillEnabled: Boolean): Boolean =
        isRecurring && stillEnabled

    // Deleted/missing alarm: never start a phantom plain-dismiss session.
    fun shouldStartSessionForFire(alarmExists: Boolean): Boolean = alarmExists

    fun shouldQueueIncomingFire(
        hasActiveRingingSession: Boolean,
        incomingAlarmId: String,
        activeAlarmId: String?
    ): Boolean {
        if (!hasActiveRingingSession) return false
        if (incomingAlarmId == activeAlarmId) return false
        return true
    }

    fun snoozeResetsTagProgress(): Boolean = true

    fun puzzleAvailable(policy: Int, nfcHardwareReady: Boolean): Boolean =
        when (policy) {
            AlarmSessionRecord.POLICY_PUZZLE_ONLY -> true
            AlarmSessionRecord.POLICY_NFC_WITH_PUZZLE -> true
            AlarmSessionRecord.POLICY_NFC_REQUIRED -> !nfcHardwareReady
            else -> false
        }

    // NFC-only with dead hardware: expose puzzle so the user is not dead-ended.
    fun forceFallbackForNfcFailure(policy: Int, nfcAvailable: Boolean): Boolean =
        policy == AlarmSessionRecord.POLICY_NFC_REQUIRED && !nfcAvailable
}