package dev.cdenn.nearfield.core

object AlarmLifecycle {

    fun shouldDisableAfterCompletion(isRecurring: Boolean): Boolean = !isRecurring

    fun shouldScheduleOnBoot(
        enabled: Boolean,
        hasActiveOrSnoozedSession: Boolean
    ): Boolean = enabled && !hasActiveOrSnoozedSession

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