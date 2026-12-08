package dev.cdenn.nearfield.core

/**
 * Pure helpers mirrored for the journey tests. Keep Android-free.
 */
object JourneyLogic {

    data class AlarmDef(
        val id: String,
        val enabled: Boolean,
        val isRecurring: Boolean,
        val requiredTagIds: List<String> = emptyList(),
        val dismissPolicy: Int = AlarmSessionRecord.POLICY_STANDARD
    )

    data class QueueState(
        val active: AlarmSessionRecord?,
        val queued: List<AlarmSessionRecord> = emptyList()
    )

    fun disableOneShotOnFire(alarm: AlarmDef): AlarmDef =
        if (!alarm.isRecurring) alarm.copy(enabled = false) else alarm

    fun shouldRescheduleAfterBoot(alarm: AlarmDef, hasSession: Boolean): Boolean =
        AlarmLifecycle.shouldScheduleOnBoot(alarm.enabled, hasSession)

    fun restoreSessionKeepsPolicy(original: AlarmSessionRecord): Int = original.dismissPolicy

    fun snoozeResetsProgress(session: AlarmSessionRecord, until: Long): AlarmSessionRecord =
        session.withSnooze(nowMillis = session.triggeredAt + 1, untilMillis = until)

    fun handleConcurrentFire(
        state: QueueState,
        incoming: AlarmSessionRecord
    ): QueueState {
        val active = state.active
        if (active != null &&
            active.state == AlarmSessionRecord.STATE_RINGING &&
            AlarmLifecycle.shouldQueueIncomingFire(true, incoming.alarmId, active.alarmId)
        ) {
            return state.copy(queued = state.queued + incoming)
        }
        return QueueState(active = incoming, queued = state.queued)
    }

    fun afterActiveResolved(state: QueueState): QueueState {
        if (state.queued.isEmpty()) return QueueState(active = null, queued = emptyList())
        val next = state.queued.first()
        return QueueState(active = next, queued = state.queued.drop(1))
    }

    fun staleFireCreatesSession(alarmExists: Boolean): Boolean =
        AlarmLifecycle.shouldStartSessionForFire(alarmExists)

    fun tagDeletionBlocked(alarms: List<AlarmDef>, tagUuid: String): Boolean =
        alarms.any { tagUuid in it.requiredTagIds }

    fun roundTripFields(
        soundVolume: Double,
        soundStart: Double,
        soundEnd: Double,
        vibPattern: Int,
        vibIntensity: Double,
        dismissPolicy: Int
    ): List<Any> = listOf(
        soundVolume, soundStart, soundEnd, vibPattern, vibIntensity, dismissPolicy
    )
}
