package dev.cdenn.nearfield.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dev.cdenn.nearfield.data.AlarmSessionStore
import dev.cdenn.nearfield.data.AlarmStore

/**
 * Re-registers enabled alarms after reboot / clock / timezone changes, restores
 * durable snoozed sessions, and relaunches an interrupted ringing session.
 *
 * One-time alarms that were already completed are disabled in the store, so they
 * are not re-armed here.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.intent.action.TIME_SET",
            "android.intent.action.QUICKBOOT_POWERON" -> restore(context)
        }
    }

    private fun restore(context: Context) {
        val scheduler = AlarmScheduler(context)
        val sessions = AlarmSessionStore(context)
        val store = AlarmStore(context)

        // Restore pending snoozes from durable sessions.
        sessions.allSnoozed().forEach { session ->
            val until = session.scheduledSnoozeAt
            if (until != null && until > System.currentTimeMillis()) {
                scheduler.scheduleSnooze(session.alarmId, session.snoozeMinutes, until)
            } else if (until != null && until <= System.currentTimeMillis()) {
                // Missed snooze while powered off — fire now.
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, AlarmService::class.java).apply {
                        action = AlarmConstants.ACTION_ALARM_FIRE
                        putExtra(AlarmConstants.EXTRA_ALARM_ID, session.alarmId)
                        putExtra(AlarmConstants.EXTRA_IS_SNOOZE_FIRE, true)
                        putExtra(AlarmConstants.EXTRA_SESSION_ID, session.sessionId)
                    }
                )
            }
        }

        // Relaunch active ringing session if process died mid-ring.
        val active = sessions.restoreActiveIntoMemory()
        if (active != null && active.state == AlarmSessionRecord.STATE_RINGING) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, AlarmService::class.java).apply {
                    action = AlarmConstants.ACTION_OPEN_ALARM
                    putExtra(AlarmConstants.EXTRA_ALARM_ID, active.alarmId)
                    putExtra(AlarmConstants.EXTRA_SESSION_ID, active.sessionId)
                }
            )
        }

        store.getAll()
            .filter {
                AlarmLifecycle.shouldScheduleOnBoot(
                    enabled = it.enabled,
                    hasActiveOrSnoozedSession = sessions.hasActiveOrSnoozedFor(it.id)
                )
            }
            .forEach { scheduler.schedule(it) }
    }
}
