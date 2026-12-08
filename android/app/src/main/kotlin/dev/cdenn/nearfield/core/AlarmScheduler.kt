package dev.cdenn.nearfield.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import dev.cdenn.nearfield.model.Alarm
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import java.util.Calendar

class AlarmScheduler(context: Context) {

    private val appContext = context.applicationContext
    private val alarmManager =
        appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun canScheduleExact(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) alarmManager.canScheduleExactAlarms() else true

    /** @return false when exact-alarm access is denied or setAlarmClock throws. */
    fun schedule(alarm: Alarm, minLeadMillis: Long = 0L): Boolean {
        if (!alarm.enabled) {
            cancel(alarm.id)
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !canScheduleExact()) {
            cancel(alarm.id)
            return false
        }
        val triggerAt = nextTriggerMillis(alarm, minLeadMillis = minLeadMillis) ?: run {
            cancel(alarm.id)
            return true
        }
        return try {
            val info = AlarmManager.AlarmClockInfo(triggerAt, showPendingIntent(alarm.id))
            alarmManager.setAlarmClock(info, firePendingIntent(alarm.id))
            true
        } catch (_: SecurityException) {
            cancel(alarm.id)
            false
        }
    }

    fun cancel(alarmId: String) {
        alarmManager.cancel(firePendingIntent(alarmId))
    }

    fun cancelSnooze(alarmId: String) {
        alarmManager.cancel(firePendingIntent(alarmId, snooze = true))
    }

    fun cancelAll(alarmId: String) {
        cancel(alarmId)
        cancelSnooze(alarmId)
    }

    // Snooze uses a separate PendingIntent so it does not clobber the recurring schedule.
    fun scheduleSnooze(alarmId: String, minutes: Int, triggerAtMillis: Long? = null): Long {
        cancelSnooze(alarmId)
        val triggerAt = triggerAtMillis
            ?: (System.currentTimeMillis() + minutes.coerceAtLeast(1) * 60_000L)
        val info = AlarmManager.AlarmClockInfo(triggerAt, showPendingIntent(alarmId))
        alarmManager.setAlarmClock(info, firePendingIntent(alarmId, snooze = true))
        return triggerAt
    }

    // Wall-clock fields so 07:00 stays 07:00 across DST; null => schedule cancels.
    fun nextTriggerMillis(
        alarm: Alarm,
        now: Calendar = Calendar.getInstance(),
        minLeadMillis: Long = 0L
    ): Long? {
        val threshold = now.timeInMillis + minLeadMillis
        val base = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, alarm.hour)
            set(Calendar.MINUTE, alarm.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        return when (alarm.recurrenceKind) {
            Alarm.KIND_WEEKLY -> nextWeekly(alarm, base, threshold)
            Alarm.KIND_EVERY_N_WEEKS -> nextEveryNWeeks(alarm, base, threshold)
            Alarm.KIND_MONTHLY_NTH_WEEKDAY -> nextMonthlyNthWeekday(alarm, base, threshold)
            Alarm.KIND_MONTHLY_DAY_OF_MONTH -> nextMonthlyDayOfMonth(alarm, base, threshold)
            else -> nextOnce(alarm, base, threshold)
        }
    }

    private fun isSkipped(alarm: Alarm, date: LocalDate): Boolean =
        alarm.skipDateEpochDay > 0L && date.toEpochDay() == alarm.skipDateEpochDay

    private fun nextOnce(alarm: Alarm, base: Calendar, threshold: Long): Long {
        var date = localDateOf(base)
        var candidate = atLocalTime(date, alarm.hour, alarm.minute)
        if (candidate <= threshold) {
            date = date.plusDays(1)
            candidate = atLocalTime(date, alarm.hour, alarm.minute)
        }
        if (isSkipped(alarm, date)) {
            date = date.plusDays(1)
            candidate = atLocalTime(date, alarm.hour, alarm.minute)
        }
        return candidate
    }

    private fun nextWeekly(alarm: Alarm, base: Calendar, threshold: Long): Long? {
        if (!alarm.repeatDays.any { it }) return nextOnce(alarm, base, threshold)
        var date = localDateOf(base)
        // One extra week of headroom so a skipped day can roll to the next match.
        repeat(15) {
            if (alarm.repeatDays[mondayFirstIndex(date)] && !isSkipped(alarm, date)) {
                val candidate = atLocalTime(date, alarm.hour, alarm.minute)
                if (candidate > threshold) return candidate
            }
            date = date.plusDays(1)
        }
        return null
    }

    private fun nextEveryNWeeks(alarm: Alarm, base: Calendar, threshold: Long): Long? {
        if (!alarm.repeatDays.any { it }) return nextOnce(alarm, base, threshold)
        val interval = alarm.intervalWeeks.coerceAtLeast(1)
        if (interval == 1) return nextWeekly(alarm, base, threshold)

        // Phase is measured in whole weeks between Monday-aligned week starts.
        val anchorDate =
            if (alarm.anchorEpochDay > 0L) LocalDate.ofEpochDay(alarm.anchorEpochDay)
            else localDateOf(base)
        val anchorWeek = mondayEpochDay(anchorDate)

        var date = localDateOf(base)
        val horizon = interval * 7 * 2 + 7
        repeat(horizon + 1) {
            if (alarm.repeatDays[mondayFirstIndex(date)] && !isSkipped(alarm, date)) {
                val weeksApart = (mondayEpochDay(date) - anchorWeek) / 7
                if (Math.floorMod(weeksApart, interval.toLong()) == 0L) {
                    val candidate = atLocalTime(date, alarm.hour, alarm.minute)
                    if (candidate > threshold) return candidate
                }
            }
            date = date.plusDays(1)
        }
        return null
    }

    private fun nextMonthlyNthWeekday(alarm: Alarm, base: Calendar, threshold: Long): Long? {
        val weekday = DayOfWeek.of(alarm.weekdayOfMonth.coerceIn(0, 6) + 1)
        var month = YearMonth.from(localDateOf(base))
        repeat(MONTH_HORIZON) {
            val date = nthWeekdayOf(month, weekday, alarm.nthOfMonth)
            if (date != null && !isSkipped(alarm, date)) {
                val candidate = atLocalTime(date, alarm.hour, alarm.minute)
                if (candidate > threshold) return candidate
            }
            month = month.plusMonths(1)
        }
        return null
    }

    private fun nextMonthlyDayOfMonth(alarm: Alarm, base: Calendar, threshold: Long): Long? {
        val day = alarm.dayOfMonth.coerceIn(1, 31)
        var month = YearMonth.from(localDateOf(base))
        repeat(MONTH_HORIZON) {
            // Months without the requested day (e.g. the 31st in February) are skipped.
            if (day <= month.lengthOfMonth()) {
                val date = month.atDay(day)
                if (!isSkipped(alarm, date)) {
                    val candidate = atLocalTime(date, alarm.hour, alarm.minute)
                    if (candidate > threshold) return candidate
                }
            }
            month = month.plusMonths(1)
        }
        return null
    }

    // null when the month has no such occurrence (e.g. a 5th Monday).
    private fun nthWeekdayOf(month: YearMonth, weekday: DayOfWeek, nth: Int): LocalDate? {
        if (nth <= Alarm.LAST_WEEK_OF_MONTH) {
            return month.atEndOfMonth().with(TemporalAdjusters.previousOrSame(weekday))
        }
        val first = month.atDay(1).with(TemporalAdjusters.nextOrSame(weekday))
        val candidate = first.plusWeeks((nth.coerceAtLeast(1) - 1).toLong())
        return if (YearMonth.from(candidate) == month) candidate else null
    }

    private fun atLocalTime(date: LocalDate, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(date.year, date.monthValue - 1, date.dayOfMonth, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun localDateOf(cal: Calendar): LocalDate = LocalDate.of(
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH) + 1,
        cal.get(Calendar.DAY_OF_MONTH)
    )

    private fun mondayEpochDay(date: LocalDate): Long =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay()

    private fun mondayFirstIndex(date: LocalDate): Int =
        date.dayOfWeek.value - 1

    private fun firePendingIntent(alarmId: String, snooze: Boolean = false): PendingIntent {
        val intent = Intent(appContext, AlarmReceiver::class.java).apply {
            action = AlarmConstants.ACTION_ALARM_FIRE
            putExtra(AlarmConstants.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmConstants.EXTRA_IS_SNOOZE_FIRE, snooze)
        }
        val requestCode = if (snooze) alarmId.hashCode() xor SNOOZE_SALT else alarmId.hashCode()
        return PendingIntent.getBroadcast(
            appContext, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun showPendingIntent(alarmId: String): PendingIntent {
        val launch = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)
            ?: Intent()
        return PendingIntent.getActivity(
            appContext, alarmId.hashCode() + 1, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private companion object {
        const val SNOOZE_SALT = 0x510022

        const val MONTH_HORIZON = 14
    }
}
