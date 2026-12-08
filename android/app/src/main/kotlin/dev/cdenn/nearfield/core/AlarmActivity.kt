package dev.cdenn.nearfield.core

import android.app.Activity
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import dev.cdenn.nearfield.R
import dev.cdenn.nearfield.data.AlarmSessionStore
import dev.cdenn.nearfield.data.AlarmStore
import dev.cdenn.nearfield.data.NfcTagStore
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Fully native ringing UI. Derives active state from the durable session store
 * so process recreation cannot downgrade an NFC alarm into a plain Dismiss button.
 */
class AlarmActivity : Activity() {

    private var sessionId: String? = null
    private var session: AlarmSessionRecord? = null

    private val nfcAdapter: NfcAdapter? by lazy { NfcAdapter.getDefaultAdapter(this) }
    private val nfcManager = NfcManager()
    private lateinit var tagStore: NfcTagStore
    private lateinit var sessionStore: AlarmSessionStore

    private var puzzle: MathPuzzle.Puzzle? = null
    private var wrongAttempts = 0
    private var showingPuzzle = false
    private var resolving = false

    private lateinit var currentTimeView: TextView
    private lateinit var alarmLabel: TextView
    private lateinit var primaryInstruction: TextView
    private lateinit var statusMessage: TextView
    private lateinit var progressText: TextView
    private lateinit var remainingText: TextView
    private lateinit var nfcHint: TextView
    private lateinit var tagGroup: View
    private lateinit var dismissButton: Button
    private lateinit var puzzleButton: Button
    private lateinit var snoozeButton: Button
    private lateinit var puzzleGroup: View
    private lateinit var puzzleIntro: TextView
    private lateinit var skipButton: Button
    private lateinit var resolutionGroup: View
    private lateinit var resolutionText: TextView

    private val clockHandler = Handler(Looper.getMainLooper())
    private val clockTick = object : Runnable {
        override fun run() {
            currentTimeView.text = wallClockNow()
            clockHandler.postDelayed(this, 1_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showWhenLockedAndTurnScreenOn()
        setContentView(R.layout.activity_alarm)

        tagStore = NfcTagStore(this)
        sessionStore = AlarmSessionStore(this)
        bindViews()
        setupPuzzleControls()
        bindFromIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        bindFromIntent(intent)
    }

    private fun bindViews() {
        currentTimeView = findViewById(R.id.currentTime)
        alarmLabel = findViewById(R.id.alarmLabel)
        primaryInstruction = findViewById(R.id.primaryInstruction)
        statusMessage = findViewById(R.id.statusMessage)
        progressText = findViewById(R.id.progressText)
        remainingText = findViewById(R.id.remainingText)
        nfcHint = findViewById(R.id.nfcHint)
        tagGroup = findViewById(R.id.tagGroup)
        dismissButton = findViewById(R.id.dismissButton)
        puzzleButton = findViewById(R.id.puzzleButton)
        snoozeButton = findViewById(R.id.snoozeButton)
        puzzleGroup = findViewById(R.id.puzzleGroup)
        puzzleIntro = findViewById(R.id.puzzleIntro)
        skipButton = findViewById(R.id.skipButton)
        resolutionGroup = findViewById(R.id.resolutionGroup)
        resolutionText = findViewById(R.id.resolutionText)

        dismissButton.setOnClickListener {
            complete(AlarmSessionRecord.COMPLETION_DISMISS)
        }
        puzzleButton.setOnClickListener { showPuzzle(deliberateFallback = true) }
        snoozeButton.setOnClickListener { sendSnooze() }
    }

    private fun bindFromIntent(intent: Intent?) {
        sessionId = intent?.getStringExtra(AlarmConstants.EXTRA_SESSION_ID)
        val alarmId = intent?.getStringExtra(AlarmConstants.EXTRA_ALARM_ID)

        var loaded = sessionId?.let { sessionStore.getSession(it) }
            ?: alarmId?.let { id ->
                sessionStore.getByAlarmId(id)
                    .firstOrNull { it.state == AlarmSessionRecord.STATE_RINGING }
            }
            ?: sessionStore.restoreActiveIntoMemory()

        // Never invent a plain-dismiss UI for a missing session.
        if (loaded == null) {
            showFatalStatus("No active alarm session. Close and reopen from the notification.")
            hideActions()
            return
        }

        // Prefer durable snapshot policy over live AlarmStore so edits mid-ring
        // cannot silently change dismissal requirements.
        session = loaded
        AlarmSession.begin(loaded)
        renderSession(loaded)
    }

    private fun renderSession(record: AlarmSessionRecord) {
        resolving = false
        showingPuzzle = false
        currentTimeView.text = wallClockNow()
        alarmLabel.text = record.label
        resolutionGroup.visibility = View.GONE

        val nfcState = nfcHardwareState()
        val forceFallback = AlarmLifecycle.forceFallbackForNfcFailure(
            record.dismissPolicy,
            nfcAvailable = nfcState == NfcHw.READY
        )

        when {
            record.usesStandardDismiss -> {
                primaryInstruction.text = "Alarm started — dismiss when ready"
                tagGroup.visibility = View.GONE
                puzzleGroup.visibility = View.GONE
                puzzleButton.visibility = View.GONE
                dismissButton.visibility = View.VISIBLE
                clearStatus()
            }
            record.usesPuzzlePrimary -> {
                primaryInstruction.text = "Solve the puzzle to dismiss"
                tagGroup.visibility = View.GONE
                dismissButton.visibility = View.GONE
                puzzleButton.visibility = View.GONE
                showPuzzle(deliberateFallback = false)
            }
            record.requiresNfc -> {
                tagGroup.visibility = View.VISIBLE
                dismissButton.visibility = View.GONE
                puzzleGroup.visibility = View.GONE
                updateNfcProgress(record)
                when (nfcState) {
                    NfcHw.UNSUPPORTED -> {
                        primaryInstruction.text = "NFC hardware unavailable"
                        setStatus("This device cannot read NFC tags.")
                        if (record.allowsPuzzle || forceFallback) {
                            showPuzzle(deliberateFallback = true)
                            puzzleIntro.text =
                                "NFC is unavailable. Solve this puzzle to dismiss."
                        }
                    }
                    NfcHw.DISABLED -> {
                        primaryInstruction.text = "NFC is turned off"
                        setStatus("Enable NFC in Settings, or use the configured fallback.")
                        puzzleButton.visibility =
                            if (record.allowsPuzzle || forceFallback) View.VISIBLE else View.GONE
                        puzzleButton.text = if (record.allowsPuzzle) {
                            "Use math puzzle instead"
                        } else {
                            "Dismiss with math puzzle"
                        }
                    }
                    NfcHw.READY -> {
                        primaryInstruction.text = "NFC scan is ready"
                        clearStatus()
                        puzzleButton.visibility =
                            if (record.allowsPuzzle) View.VISIBLE else View.GONE
                        puzzleButton.text = "Use math puzzle instead"
                    }
                }
            }
            else -> {
                // Defensive: unknown policy → treat as standard but surface status.
                primaryInstruction.text = "Alarm started"
                dismissButton.visibility = View.VISIBLE
                setStatus("Unknown dismiss policy — using dismiss button.")
            }
        }

        snoozeButton.visibility = if (record.allowSnooze) View.VISIBLE else View.GONE
        snoozeButton.text = "Snooze ${record.snoozeMinutes} min"
    }

    private fun updateNfcProgress(record: AlarmSessionRecord) {
        val required = record.requiredTagIds
        if (record.isNfcComplete()) {
            primaryInstruction.text = "All required tags completed"
            complete(AlarmSessionRecord.COMPLETION_NFC)
            return
        }
        progressText.text = "${record.tappedCount()} of ${required.size} tags complete"
        val remainingNames = record.remainingTagIds().map { uuid ->
            tagStore.get(uuid)?.name?.takeIf { it.isNotBlank() } ?: "Saved tag"
        }
        remainingText.text = if (remainingNames.isEmpty()) {
            "All tags collected"
        } else {
            "Still needed: ${remainingNames.joinToString(", ")}"
        }
        nfcHint.text = "Hold the phone to each remaining tag"
    }

    // ---- NFC ----

    override fun onResume() {
        super.onResume()
        clockHandler.post(clockTick)
        val record = session ?: return
        if (record.requiresNfc && !showingPuzzle && nfcHardwareState() == NfcHw.READY) {
            enableReader()
            primaryInstruction.text = "NFC scan is ready"
        }
    }

    override fun onPause() {
        clockHandler.removeCallbacks(clockTick)
        runCatching { nfcAdapter?.disableReaderMode(this) }
        super.onPause()
    }

    private fun enableReader() {
        val adapter = nfcAdapter ?: return
        val flags = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or
            NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS
        adapter.enableReaderMode(this, ::onTag, flags, null)
    }

    private fun onTag(tag: Tag) {
        val valid: Boolean
        val uuid: String?
        try {
            val decoded = nfcManager.readTag(tag)
            valid = nfcManager.isValid(decoded)
            uuid = decoded.appUuidHex
        } catch (_: Exception) {
            runOnUiThread {
                setStatus("Couldn't read that tag — hold steady and try again.")
                primaryInstruction.text = "Tag read failed"
            }
            return
        }
        runOnUiThread { handleTap(uuid, valid) }
    }

    private fun handleTap(uuid: String?, valid: Boolean) {
        if (resolving) return
        var record = session ?: return
        if (!valid || uuid == null) {
            setStatus("Not one of this alarm's tags.")
            primaryInstruction.text = "Incorrect tag scanned"
            return
        }
        val outcome = AlarmSession.tap(uuid)
        record = AlarmSession.current ?: record
        session = record
        sessionStore.save(record)

        when (outcome) {
            TapOutcome.ACCEPTED -> {
                setStatus("Tag accepted.")
                primaryInstruction.text = "Required tag accepted"
                updateNfcProgress(record)
            }
            TapOutcome.DUPLICATE -> {
                setStatus("You already scanned that tag.")
                primaryInstruction.text = "Tag already accepted"
            }
            TapOutcome.WRONG_TAG -> {
                setStatus("That tag is not required for this alarm.")
                primaryInstruction.text = "Incorrect tag scanned"
            }
            TapOutcome.NOT_APPLICABLE -> {
                setStatus("NFC dismiss is not active for this alarm.")
            }
        }
    }

    // ---- Puzzle ----

    private fun setupPuzzleControls() {
        findViewById<Button>(R.id.puzzleSubmit).setOnClickListener { checkPuzzle() }
        skipButton.setOnClickListener { backToNfc() }
    }

    private fun showPuzzle(deliberateFallback: Boolean) {
        val record = session ?: return
        showingPuzzle = true
        puzzle = MathPuzzle.generate()
        wrongAttempts = 0
        findViewById<TextView>(R.id.puzzleExpression).text = puzzle!!.expression
        findViewById<EditText>(R.id.puzzleAnswer).text?.clear()
        findViewById<TextView>(R.id.puzzleFeedback).text = ""
        puzzleGroup.visibility = View.VISIBLE
        puzzleButton.visibility = View.GONE
        skipButton.visibility =
            if (record.requiresNfc && nfcHardwareState() == NfcHw.READY) View.VISIBLE else View.GONE
        skipButton.text = "Back to NFC"
        puzzleIntro.text = when {
            record.usesPuzzlePrimary -> "Solve this puzzle to dismiss the alarm"
            deliberateFallback -> "Math puzzle is an alternate dismissal route"
            else -> "Solve this puzzle to dismiss the alarm"
        }
        primaryInstruction.text = if (record.usesPuzzlePrimary) {
            "Puzzle ready"
        } else {
            "Puzzle fallback opened"
        }
        runCatching { nfcAdapter?.disableReaderMode(this) }
    }

    private fun checkPuzzle() {
        val p = puzzle ?: return
        val entered = findViewById<EditText>(R.id.puzzleAnswer).text.toString().trim().toIntOrNull()
        val feedback = findViewById<TextView>(R.id.puzzleFeedback)
        if (entered == p.answer) {
            val updated = session?.withFallbackUsed(AlarmSessionRecord.COMPLETION_PUZZLE)
            if (updated != null) {
                session = updated
                sessionStore.save(updated)
                AlarmSession.begin(updated)
            }
            complete(AlarmSessionRecord.COMPLETION_PUZZLE)
            return
        }
        wrongAttempts++
        feedback.text = "Incorrect answer — try again"
        primaryInstruction.text = "Incorrect puzzle answer"
        setStatus("That answer is not correct.")
        findViewById<EditText>(R.id.puzzleAnswer).text?.clear()
        // Safe retry: regenerate after several misses so answers cannot be brute-forced easily,
        // while still allowing unlimited attempts.
        if (wrongAttempts >= MAX_WRONG) {
            puzzle = MathPuzzle.generate()
            findViewById<TextView>(R.id.puzzleExpression).text = puzzle!!.expression
            feedback.text = "New puzzle — keep trying"
            wrongAttempts = 0
            if (session?.requiresNfc == true && nfcHardwareState() == NfcHw.READY) {
                skipButton.visibility = View.VISIBLE
            }
        }
    }

    private fun backToNfc() {
        showingPuzzle = false
        puzzleGroup.visibility = View.GONE
        val record = session ?: return
        puzzleButton.visibility = if (record.allowsPuzzle) View.VISIBLE else View.GONE
        clearStatus()
        renderSession(record)
        if (nfcHardwareState() == NfcHw.READY) enableReader()
    }

    // ---- actions ----

    private fun complete(method: String) {
        if (resolving) return
        resolving = true
        val record = session
        val message = when (method) {
            AlarmSessionRecord.COMPLETION_NFC -> {
                val n = record?.tappedTagIds?.size ?: 0
                "Dismissed with $n NFC ${if (n == 1) "tag" else "tags"}"
            }
            AlarmSessionRecord.COMPLETION_PUZZLE ->
                if (record?.requiresNfc == true) "Dismissed with math fallback"
                else "Dismissed with math puzzle"
            else -> "Alarm dismissed"
        } + nextOccurrenceSuffix(record)

        showResolution(message)
        startService(Intent(this, AlarmService::class.java).apply {
            action = AlarmConstants.ACTION_DISMISS
            putExtra(AlarmConstants.EXTRA_COMPLETION_METHOD, method)
            putExtra(AlarmConstants.EXTRA_SESSION_ID, sessionId ?: record?.sessionId)
            putExtra(AlarmConstants.EXTRA_ALARM_ID, record?.alarmId)
        })
        clockHandler.postDelayed({ finish() }, RESOLUTION_DELAY_MS)
    }

    private fun sendSnooze() {
        if (resolving) return
        resolving = true
        val record = session
        val minutes = record?.snoozeMinutes ?: 5
        val until = System.currentTimeMillis() + minutes * 60_000L
        val untilText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(until))
        showResolution("Snoozed until $untilText")
        startService(Intent(this, AlarmService::class.java).apply {
            action = AlarmConstants.ACTION_SNOOZE
            putExtra(AlarmConstants.EXTRA_ALARM_ID, record?.alarmId)
            putExtra(AlarmConstants.EXTRA_SESSION_ID, sessionId ?: record?.sessionId)
        })
        clockHandler.postDelayed({ finish() }, RESOLUTION_DELAY_MS)
    }

    private fun nextOccurrenceSuffix(record: AlarmSessionRecord?): String {
        if (record == null) return ""
        if (!record.isRecurring) return "\nOne-time alarm completed"
        val alarm = AlarmStore(this).get(record.alarmId) ?: return ""
        val next = AlarmScheduler(this).nextTriggerMillis(alarm, minLeadMillis = 60_000L) ?: return ""
        val cal = Calendar.getInstance().apply { timeInMillis = next }
        val today = Calendar.getInstance()
        val label = when {
            cal.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR) &&
                cal.get(Calendar.YEAR) == today.get(Calendar.YEAR) -> "today"
            else -> {
                val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
                if (cal.get(Calendar.DAY_OF_YEAR) == tomorrow.get(Calendar.DAY_OF_YEAR) &&
                    cal.get(Calendar.YEAR) == tomorrow.get(Calendar.YEAR)
                ) "tomorrow"
                else SimpleDateFormat("EEE", Locale.getDefault()).format(cal.time)
            }
        }
        val time = String.format(
            Locale.getDefault(),
            "%02d:%02d",
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE)
        )
        return "\nNext occurrence: $label at $time"
    }

    private fun showResolution(message: String) {
        hideActions()
        tagGroup.visibility = View.GONE
        puzzleGroup.visibility = View.GONE
        resolutionGroup.visibility = View.VISIBLE
        resolutionText.text = message
        primaryInstruction.text = "Alarm resolved"
        clearStatus()
    }

    private fun hideActions() {
        dismissButton.visibility = View.GONE
        puzzleButton.visibility = View.GONE
        snoozeButton.visibility = View.GONE
    }

    private fun setStatus(message: String) {
        statusMessage.visibility = View.VISIBLE
        statusMessage.text = message
    }

    private fun clearStatus() {
        statusMessage.text = ""
        statusMessage.visibility = View.GONE
    }

    private fun showFatalStatus(message: String) {
        primaryInstruction.text = "Unable to restore alarm"
        setStatus(message)
    }

    private fun wallClockNow(): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

    private enum class NfcHw { READY, DISABLED, UNSUPPORTED }

    private fun nfcHardwareState(): NfcHw {
        val adapter = nfcAdapter ?: return NfcHw.UNSUPPORTED
        return if (adapter.isEnabled) NfcHw.READY else NfcHw.DISABLED
    }

    private fun showWhenLockedAndTurnScreenOn() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Suppress("DEPRECATION", "MissingSuperCall")
    override fun onBackPressed() {
        // no-op: dismissal must go through the configured policy
    }

    private companion object {
        const val MAX_WRONG = 3
        const val RESOLUTION_DELAY_MS = 1_600L
    }
}
