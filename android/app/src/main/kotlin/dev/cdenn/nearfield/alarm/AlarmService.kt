package dev.cdenn.nearfield.alarm

import dev.cdenn.nearfield.session.AlarmSession
import dev.cdenn.nearfield.session.AlarmSessionRecord
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import dev.cdenn.nearfield.R
import dev.cdenn.nearfield.session.AlarmSessionStore
import dev.cdenn.nearfield.pigeon.AlarmBridge

class AlarmService : Service() {

    private lateinit var wakeLock: PowerManager.WakeLock
    private var audio: AlarmAudioPlayer? = null
    private var vibrator: AlarmVibrator? = null
    private var currentSessionId: String? = null

    private val sessionStore by lazy { AlarmSessionStore(this) }
    private val alarmStore by lazy { AlarmStore(this) }
    private val scheduler by lazy { AlarmScheduler(this) }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            AlarmConstants.ACTION_ALARM_FIRE ->
                handleFire(
                    alarmId = intent.getStringExtra(AlarmConstants.EXTRA_ALARM_ID),
                    isSnoozeFire = intent.getBooleanExtra(AlarmConstants.EXTRA_IS_SNOOZE_FIRE, false),
                    existingSessionId = intent.getStringExtra(AlarmConstants.EXTRA_SESSION_ID)
                )
            AlarmConstants.ACTION_OPEN_ALARM ->
                reopen(
                    alarmId = intent.getStringExtra(AlarmConstants.EXTRA_ALARM_ID),
                    sessionId = intent.getStringExtra(AlarmConstants.EXTRA_SESSION_ID)
                )
            AlarmConstants.ACTION_DISMISS ->
                dismiss(
                    method = intent.getStringExtra(AlarmConstants.EXTRA_COMPLETION_METHOD)
                        ?: AlarmSessionRecord.COMPLETION_DISMISS,
                    sessionId = intent.getStringExtra(AlarmConstants.EXTRA_SESSION_ID)
                )
            AlarmConstants.ACTION_SNOOZE ->
                snooze(intent.getStringExtra(AlarmConstants.EXTRA_SESSION_ID))
            else -> if (currentSessionId == null && sessionStore.getActive() == null) stopSelf()
        }
        return START_REDELIVER_INTENT
    }

    private fun handleFire(alarmId: String?, isSnoozeFire: Boolean, existingSessionId: String?) {
        if (alarmId == null) {
            stopSelf(); return
        }
        val alarm = alarmStore.get(alarmId)
        if (alarm == null) {
            scheduler.cancelAll(alarmId)
            stopSelf()
            return
        }

        val active = sessionStore.getActive()
        if (active != null &&
            active.state == AlarmSessionRecord.STATE_RINGING &&
            AlarmLifecycle.shouldQueueIncomingFire(true, alarmId, active.alarmId)
        ) {
            queueIncomingFire(alarm, isSnoozeFire, existingSessionId)
            if (!alarm.isRecurring && alarm.enabled) {
                alarmStore.put(alarm.copy(enabled = false))
                scheduler.cancel(alarm.id)
            }
            return
        }

        val session = resolveSessionForFire(alarm, isSnoozeFire, existingSessionId)

        // One-time alarms: disable the definition as soon as this occurrence
        // starts so reboot / timezone reschedule cannot re-arm it. The durable
        // session (and snooze PI) continue to own the active occurrence.
        if (!isSnoozeFire && !alarm.isRecurring && alarm.enabled) {
            alarmStore.put(alarm.copy(enabled = false))
            scheduler.cancel(alarm.id)
        }

        ring(session, alarm)
    }

    private fun queueIncomingFire(
        alarm: Alarm,
        isSnoozeFire: Boolean,
        existingSessionId: String?
    ) {
        val existing = findExistingSession(alarm.id, isSnoozeFire, existingSessionId)
        if (existing != null) {
            sessionStore.enqueueSession(existing.withResumeRinging(System.currentTimeMillis()))
        } else {
            sessionStore.enqueueFire(alarm)
        }
    }

    private fun findExistingSession(
        alarmId: String,
        isSnoozeFire: Boolean,
        existingSessionId: String?
    ): AlarmSessionRecord? {
        if (existingSessionId != null) {
            sessionStore.getSession(existingSessionId)?.let { return it }
        }
        if (isSnoozeFire) {
            return sessionStore.getByAlarmId(alarmId)
                .firstOrNull { it.state == AlarmSessionRecord.STATE_SNOOZED }
        }
        return null
    }

    private fun resolveSessionForFire(
        alarm: Alarm,
        isSnoozeFire: Boolean,
        existingSessionId: String?
    ): AlarmSessionRecord {
        val existing = findExistingSession(alarm.id, isSnoozeFire, existingSessionId)
        if (existing != null) {
            sessionStore.completeOtherOpenSessions(alarm.id, existing.sessionId)
            return sessionStore.activate(existing.withResumeRinging(System.currentTimeMillis()))
        }
        return sessionStore.createRingingSession(alarm)
    }

    private fun resolveCommandSession(sessionId: String?): AlarmSessionRecord? {
        val active = sessionStore.getActive() ?: AlarmSession.current ?: return null
        if (sessionId != null && active.sessionId != sessionId) return null
        return active
    }

    private fun reopen(alarmId: String?, sessionId: String?) {
        val session = when {
            sessionId != null -> sessionStore.getSession(sessionId)
            alarmId != null -> sessionStore.getByAlarmId(alarmId)
                .firstOrNull { it.state == AlarmSessionRecord.STATE_RINGING }
            else -> sessionStore.restoreActiveIntoMemory()
        }

        if (session == null || session.state != AlarmSessionRecord.STATE_RINGING) {
            if (currentSessionId == null) stopSelf()
            return
        }
        val activated = sessionStore.activate(session)
        ring(activated, alarmStore.get(activated.alarmId))
    }

    private fun ring(session: AlarmSessionRecord, alarm: Alarm?) {
        currentSessionId = session.sessionId
        AlarmSession.begin(session)

        if (!wakeLock.isHeld) wakeLock.acquire(AlarmConstants.WAKELOCK_TIMEOUT_MS)
        startInForeground(session)

        audio?.stop()
        audio = AlarmAudioPlayer(this).also {
            it.start(
                soundUri = session.soundUri ?: alarm?.soundUri,
                crescendoSeconds = AlarmConstants.CRESCENDO_SECONDS,
                volume = session.soundVolume,
                startPosition = session.soundStartPosition,
                endPosition = session.soundEndPosition
            )
        }
        vibrator?.stop()
        if (session.vibrate) {
            vibrator = AlarmVibrator(this).also {
                it.start(session.vibrationPattern, session.vibrationIntensity)
            }
        } else {
            vibrator = null
        }

        startActivity(
            Intent(this, AlarmActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(AlarmConstants.EXTRA_ALARM_ID, session.alarmId)
                .putExtra(AlarmConstants.EXTRA_SESSION_ID, session.sessionId)
        )
    }

    private fun dismiss(method: String, sessionId: String?) {
        val session = resolveCommandSession(sessionId)
        if (session == null) {
            if (sessionStore.getActive() == null && AlarmSession.current == null) {
                teardownMediaOnly()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return
        }

        val completed = session.withCompleted(System.currentTimeMillis(), method)
            .copy(state = AlarmSessionRecord.STATE_COMPLETED)
        sessionStore.markCompleted(completed)

        if (AlarmLifecycle.shouldDisableAfterCompletion(session.isRecurring)) {
            alarmStore.get(session.alarmId)?.let { alarm ->
                alarmStore.put(alarm.copy(enabled = false))
                scheduler.cancelAll(alarm.id)
            }
        } else {
            scheduler.cancelSnooze(session.alarmId)
            alarmStore.get(session.alarmId)?.let { alarm ->
                if (AlarmLifecycle.shouldRearmRecurringAfterDismiss(
                        isRecurring = session.isRecurring,
                        stillEnabled = alarm.enabled
                    )
                ) {
                    scheduler.schedule(alarm, minLeadMillis = 60_000L)
                }
            }
        }

        teardownMediaOnly()
        AlarmBridge.flutterApi?.onAlarmStateChanged(
            session.alarmId,
            if (session.isRecurring) "dismissed" else "completed"
        ) { }

        advanceQueueOrStop()
    }

    private fun snooze(sessionId: String?) {
        val session = resolveCommandSession(sessionId) ?: return
        if (!session.allowSnooze) return

        val minutes = session.snoozeMinutes.coerceAtLeast(1)
        val until = scheduler.scheduleSnooze(session.alarmId, minutes)
        val snoozed = session.withSnooze(System.currentTimeMillis(), until)
            .copy(
                completionMethod = AlarmSessionRecord.COMPLETION_SNOOZE,
                completedAt = System.currentTimeMillis()
            )
        sessionStore.markSnoozed(snoozed)

        teardownMediaOnly()
        AlarmBridge.flutterApi?.onAlarmStateChanged(session.alarmId, "snoozed") { }

        advanceQueueOrStop()
    }

    private fun advanceQueueOrStop() {
        val next = sessionStore.promoteNextQueued()
        if (next != null) {
            ring(next, alarmStore.get(next.alarmId))
        } else {
            currentSessionId = null
            if (wakeLock.isHeld) wakeLock.release()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun teardownMediaOnly() {
        audio?.stop(); audio = null
        vibrator?.stop(); vibrator = null
        AlarmSession.clear()
    }

    private fun startInForeground(session: AlarmSessionRecord) {
        val notification = buildNotification(session)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                AlarmConstants.FOREGROUND_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(AlarmConstants.FOREGROUND_NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(session: AlarmSessionRecord): Notification {
        val open = PendingIntent.getActivity(
            this,
            session.sessionId.hashCode(),
            Intent(this, AlarmActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(AlarmConstants.EXTRA_ALARM_ID, session.alarmId)
                .putExtra(AlarmConstants.EXTRA_SESSION_ID, session.sessionId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val content = when {
            session.requiresNfc -> "Tap required NFC tags to dismiss"
            session.usesPuzzlePrimary -> "Solve the puzzle to dismiss"
            else -> "Tap to open alarm"
        }

        val builder = NotificationCompat.Builder(this, AlarmConstants.CHANNEL_ID)
            .setContentTitle(session.label)
            .setContentText(content)
            .setSmallIcon(R.drawable.ic_stat_near_field)
            .setColor(getColor(R.color.nothing_red))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(open, true)
            .setContentIntent(open)

        // Never offer a notification dismiss that bypasses NFC requirements.
        if (session.allowSnooze) {
            val snoozePi = PendingIntent.getService(
                this,
                session.sessionId.hashCode() + 17,
                Intent(this, AlarmService::class.java).apply {
                    action = AlarmConstants.ACTION_SNOOZE
                    putExtra(AlarmConstants.EXTRA_ALARM_ID, session.alarmId)
                    putExtra(AlarmConstants.EXTRA_SESSION_ID, session.sessionId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Snooze", snoozePi)
        }

        return builder.build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(AlarmConstants.CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            AlarmConstants.CHANNEL_ID, AlarmConstants.CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Shows the active alarm over the lock screen"
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        audio?.stop()
        vibrator?.stop()
        if (::wakeLock.isInitialized && wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object {
        const val WAKELOCK_TAG = "nfcalarm:AlarmService"
    }
}
