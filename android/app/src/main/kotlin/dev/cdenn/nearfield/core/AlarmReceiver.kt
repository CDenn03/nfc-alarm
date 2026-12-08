package dev.cdenn.nearfield.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dev.cdenn.nearfield.data.AlarmStore

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AlarmConstants.ACTION_ALARM_FIRE) return
        val alarmId = intent.getStringExtra(AlarmConstants.EXTRA_ALARM_ID) ?: return
        val alarm = AlarmStore(context).get(alarmId)
        if (!AlarmLifecycle.shouldStartSessionForFire(alarm != null)) {
            // Stale PendingIntent after delete — cancel both legs defensively.
            AlarmScheduler(context).cancelAll(alarmId)
            return
        }

        val serviceIntent = Intent(context, AlarmService::class.java).apply {
            action = AlarmConstants.ACTION_ALARM_FIRE
            putExtra(AlarmConstants.EXTRA_ALARM_ID, alarmId)
            putExtra(
                AlarmConstants.EXTRA_IS_SNOOZE_FIRE,
                intent.getBooleanExtra(AlarmConstants.EXTRA_IS_SNOOZE_FIRE, false)
            )
        }
        ContextCompat.startForegroundService(context, serviceIntent)

        // One-shots disable on fire in AlarmService; only recurring alarms re-arm here.
        if (alarm != null && alarm.isRecurring) {
            AlarmScheduler(context).schedule(alarm, minLeadMillis = 60_000L)
        }
    }
}
