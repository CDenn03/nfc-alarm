package dev.cdenn.nearfield.core
import java.util.Calendar
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.security.MessageDigest

var pass = 0; var fail = 0
fun check(name: String, cond: Boolean) { if (cond) { pass++ } else { fail++; println("  FAIL: $name") } }

fun cal(y:Int,mo:Int,d:Int,h:Int,mi:Int): Calendar =
    Calendar.getInstance().apply { clear(); set(y,mo,d,h,mi,0) }

fun main() {
    // ---------- MathPuzzle: expression must evaluate to the stated answer ----------
    val re = Regex("""\((\d+) ([+\-]) (\d+)\) ([+\-]) \((\d+) × (\d+)\)""")
    repeat(200000) {
        val p = MathPuzzle.generate()
        val m = re.matchEntire(p.expression)
        check("puzzle parses: ${p.expression}", m != null)
        if (m != null) {
            val (a,o1,b,o2,c,d) = m.destructured
            val g1 = if (o1=="+") a.toInt()+b.toInt() else a.toInt()-b.toInt()
            val g2 = c.toInt()*d.toInt()
            val ans = if (o2=="+") g1+g2 else g1-g2
            check("puzzle answer correct for ${p.expression}", ans == p.answer)
        }
    }

    // ---------- AlarmSession: AND logic ----------
    AlarmSession.begin("a1", listOf("t1","t2","t3"))
    check("not complete at start", !AlarmSession.isComplete())
    check("tap t1 new", AlarmSession.tap("t1") == TapOutcome.ACCEPTED)
    check("tap t1 again -> duplicate", AlarmSession.tap("t1") == TapOutcome.DUPLICATE)
    check("count=1", AlarmSession.tappedCount()==1)
    check("wrong tag ignored", AlarmSession.tap("zzz") == TapOutcome.WRONG_TAG)
    check("remaining t2,t3", AlarmSession.remaining()==listOf("t2","t3"))
    AlarmSession.tap("t2"); AlarmSession.tap("t3")
    check("complete after all", AlarmSession.isComplete())
    AlarmSession.begin("a2", emptyList())
    check("empty required never complete", !AlarmSession.isComplete())

    // ---------- One-time does not re-arm ----------
    val once = JourneyLogic.AlarmDef("once1", enabled = true, isRecurring = false)
    val afterFire = JourneyLogic.disableOneShotOnFire(once)
    check("one-shot disabled on fire", !afterFire.enabled)
    check("boot skips disabled one-shot", !JourneyLogic.shouldRescheduleAfterBoot(afterFire, hasSession = false))
    check("boot skips while session active",
        !JourneyLogic.shouldRescheduleAfterBoot(once.copy(enabled = true), hasSession = true))
    check("recurring still schedules on boot",
        JourneyLogic.shouldRescheduleAfterBoot(
            JourneyLogic.AlarmDef("r1", enabled = true, isRecurring = true),
            hasSession = false
        ))
    check("completed one-shot stays disabled after timezone-style reschedule",
        !JourneyLogic.shouldRescheduleAfterBoot(afterFire, hasSession = false))

    // ---------- Delete/disable cancel semantics (pure) ----------
    check("disable after completion for one-shot",
        AlarmLifecycle.shouldDisableAfterCompletion(isRecurring = false))
    check("keep enabled after completion for recurring",
        !AlarmLifecycle.shouldDisableAfterCompletion(isRecurring = true))

    // ---------- NFC session survives restore ----------
    val nfcSession = AlarmSessionRecord.fromAlarmSnapshot(
        sessionId = "s1",
        alarmId = "a-nfc",
        label = "Morning",
        hour = 7,
        minute = 0,
        requiredTagIds = listOf("t1", "t2"),
        dismissPolicy = AlarmSessionRecord.POLICY_NFC_REQUIRED,
        allowSnooze = true,
        snoozeMinutes = 5,
        soundUri = null,
        soundVolume = 0.8,
        soundStartPosition = 0.1,
        soundEndPosition = 0.9,
        vibrate = true,
        vibrationPattern = 2,
        vibrationIntensity = 0.5,
        isRecurring = false,
        triggeredAt = 1_000L
    )
    AlarmSession.begin(nfcSession)
    check("restored policy stays NFC required",
        JourneyLogic.restoreSessionKeepsPolicy(AlarmSession.current!!) ==
            AlarmSessionRecord.POLICY_NFC_REQUIRED)
    check("restored session requires NFC", AlarmSession.current!!.requiresNfc)
    check("restored session has no standard dismiss", !AlarmSession.current!!.usesStandardDismiss)

    // ---------- Tapped-tag progress restored ----------
    val (progressed, _) = nfcSession.withTap("t1")
    AlarmSession.begin(progressed)
    check("restored tapped count", AlarmSession.tappedCount() == 1)
    check("restored remaining", AlarmSession.remaining() == listOf("t2"))

    // ---------- Snooze resets NFC progress ----------
    val snoozed = JourneyLogic.snoozeResetsProgress(progressed, until = 2_000L)
    check("snooze clears taps", snoozed.tappedTagIds.isEmpty())
    check("snooze keeps NFC policy", snoozed.dismissPolicy == AlarmSessionRecord.POLICY_NFC_REQUIRED)
    check("lifecycle says snooze resets", AlarmLifecycle.snoozeResetsTagProgress())

    // ---------- Fallback policy ----------
    check("NFC-only: no puzzle when NFC ready",
        !AlarmLifecycle.puzzleAvailable(AlarmSessionRecord.POLICY_NFC_REQUIRED, nfcHardwareReady = true))
    check("NFC-only: puzzle when NFC dead",
        AlarmLifecycle.puzzleAvailable(AlarmSessionRecord.POLICY_NFC_REQUIRED, nfcHardwareReady = false))
    check("NFC+puzzle: puzzle available",
        AlarmLifecycle.puzzleAvailable(AlarmSessionRecord.POLICY_NFC_WITH_PUZZLE, nfcHardwareReady = true))
    check("puzzle-only: puzzle available",
        AlarmLifecycle.puzzleAvailable(AlarmSessionRecord.POLICY_PUZZLE_ONLY, nfcHardwareReady = false))
    check("standard: no puzzle",
        !AlarmLifecycle.puzzleAvailable(AlarmSessionRecord.POLICY_STANDARD, nfcHardwareReady = true))

    // ---------- Concurrent queue strategy ----------
    val first = nfcSession.copy(sessionId = "q1", alarmId = "a1", state = AlarmSessionRecord.STATE_RINGING)
    val second = nfcSession.copy(sessionId = "q2", alarmId = "a2", state = AlarmSessionRecord.STATE_RINGING)
    var queue = JourneyLogic.QueueState(active = first)
    queue = JourneyLogic.handleConcurrentFire(queue, second)
    check("second fire queued", queue.queued.size == 1 && queue.active?.alarmId == "a1")
    queue = JourneyLogic.afterActiveResolved(queue)
    check("queue promotes second", queue.active?.alarmId == "a2" && queue.queued.isEmpty())
    val same = JourneyLogic.handleConcurrentFire(
        JourneyLogic.QueueState(active = first),
        first.copy(sessionId = "dup")
    )
    check("same alarm not double-queued", same.queued.isEmpty())

    // ---------- Stale broadcast ----------
    check("unknown alarm does not start session", !JourneyLogic.staleFireCreatesSession(false))
    check("known alarm may start session", JourneyLogic.staleFireCreatesSession(true))

    // ---------- Tag deletion dependency ----------
    val deps = listOf(
        JourneyLogic.AlarmDef("a1", true, false, requiredTagIds = listOf("tag-x")),
        JourneyLogic.AlarmDef("a2", true, true, requiredTagIds = listOf("other"))
    )
    check("tag delete blocked when referenced", JourneyLogic.tagDeletionBlocked(deps, "tag-x"))
    check("tag delete allowed when free", !JourneyLogic.tagDeletionBlocked(deps, "missing"))

    // ---------- New fields round-trip ----------
    val fields = JourneyLogic.roundTripFields(0.75, 0.2, 0.8, 3, 0.4, 2)
    check("round-trip volume", fields[0] == 0.75)
    check("round-trip start", fields[1] == 0.2)
    check("round-trip end", fields[2] == 0.8)
    check("round-trip vib pattern", fields[3] == 3)
    check("round-trip vib intensity", fields[4] == 0.4)
    check("round-trip dismiss policy", fields[5] == 2)
    val restoredFields = AlarmSession.current!!.let {
        // reload from progressed+policy snapshot fields on nfcSession
        listOf(
            nfcSession.soundVolume, nfcSession.soundStartPosition, nfcSession.soundEndPosition,
            nfcSession.vibrationPattern, nfcSession.vibrationIntensity, nfcSession.dismissPolicy
        )
    }
    check("session snapshot retains sound/vib/policy",
        restoredFields == listOf(0.8, 0.1, 0.9, 2, 0.5, AlarmSessionRecord.POLICY_NFC_REQUIRED))

    // ---------- Scheduler: one-shot ----------
    val now = cal(2026,7,22,10,0) // Sat 22 Aug 2026, 10:00
    val oneShot = TAlarm(7,0, List(7){false})
    val t1 = SchedulerLogic.nextTriggerMillis(oneShot, now)!!
    val c1 = Calendar.getInstance().apply { timeInMillis = t1 }
    check("one-shot 07:00 past -> tomorrow", c1.get(Calendar.DAY_OF_MONTH)==23 && c1.get(Calendar.HOUR_OF_DAY)==7)

    val oneShotFuture = TAlarm(15,30, List(7){false})
    val t2 = SchedulerLogic.nextTriggerMillis(oneShotFuture, now)!!
    val c2 = Calendar.getInstance().apply { timeInMillis = t2 }
    check("one-shot 15:30 future -> today", c2.get(Calendar.DAY_OF_MONTH)==22 && c2.get(Calendar.HOUR_OF_DAY)==15)

    // exactly now -> should push to tomorrow (<= threshold)
    val exactNow = TAlarm(10,0, List(7){false})
    val t3 = SchedulerLogic.nextTriggerMillis(exactNow, now)!!
    val c3 = Calendar.getInstance().apply { timeInMillis = t3 }
    check("one-shot == now -> tomorrow", c3.get(Calendar.DAY_OF_MONTH)==23)

    // ---------- Scheduler: recurring weekday index mapping ----------
    // repeatDays Mon..Sun. Sat=index5. now is Saturday 10:00, alarm 07:00 Sat only -> next Saturday (29th)
    val satOnly = TAlarm(7,0, List(7){ it==5 })
    val ts = SchedulerLogic.nextTriggerMillis(satOnly, now)!!
    val cs = Calendar.getInstance().apply { timeInMillis = ts }
    check("Sat-only 07:00 (past today) -> next Sat 29", cs.get(Calendar.DAY_OF_MONTH)==29 && cs.get(Calendar.DAY_OF_WEEK)==Calendar.SATURDAY)

    // Sat 15:30 future, Sat only -> today 22nd
    val satFuture = TAlarm(15,30, List(7){ it==5 })
    val tsf = Calendar.getInstance().apply { timeInMillis = SchedulerLogic.nextTriggerMillis(satFuture, now)!! }
    check("Sat-only 15:30 future -> today 22", tsf.get(Calendar.DAY_OF_MONTH)==22)

    // Weekdays Mon-Fri, now Sat -> next Monday 24
    val weekdays = TAlarm(7,0, List(7){ it<5 })
    val tw = Calendar.getInstance().apply { timeInMillis = SchedulerLogic.nextTriggerMillis(weekdays, now)!! }
    check("Weekdays from Sat -> Mon 24", tw.get(Calendar.DAY_OF_MONTH)==24 && tw.get(Calendar.DAY_OF_WEEK)==Calendar.MONDAY)

    // Sunday only, now Sat -> tomorrow Sun 23
    val sunOnly = TAlarm(9,0, List(7){ it==6 })
    val tsu = Calendar.getInstance().apply { timeInMillis = SchedulerLogic.nextTriggerMillis(sunOnly, now)!! }
    check("Sun-only from Sat -> Sun 23", tsu.get(Calendar.DAY_OF_MONTH)==23 && tsu.get(Calendar.DAY_OF_WEEK)==Calendar.SUNDAY)

    // ---------- Scheduler: double-fire guard (post-fire reschedule) ----------
    // Simulate firing at exactly 07:00 Sat for a daily alarm; reschedule with 60s lead
    // must NOT return today 07:00 again (would double-fire), must be tomorrow.
    val daily = TAlarm(7,0, List(7){true})
    val fireNow = cal(2026,7,22,7,0)
    val nextAfterFire = Calendar.getInstance().apply {
        timeInMillis = SchedulerLogic.nextTriggerMillis(daily, fireNow, 60_000L)!!
    }
    check("daily reschedule after fire -> tomorrow 23 (no same-minute)", nextAfterFire.get(Calendar.DAY_OF_MONTH)==23)

    // And a hair BEFORE the boundary (broadcast arrives 500ms early) still must skip today
    val fireEarly = Calendar.getInstance().apply { clear(); set(2026,7,22,6,59,59); set(Calendar.MILLISECOND,500) }
    val nextEarly = Calendar.getInstance().apply {
        timeInMillis = SchedulerLogic.nextTriggerMillis(daily, fireEarly, 60_000L)!!
    }
    check("daily reschedule 0.5s early + 60s lead -> tomorrow 23", nextEarly.get(Calendar.DAY_OF_MONTH)==23)
    // without the lead guard this would be TODAY 07:00 (the bug we fixed):
    val nextNoLead = Calendar.getInstance().apply {
        timeInMillis = SchedulerLogic.nextTriggerMillis(daily, fireEarly, 0L)!!
    }
    check("control: no-lead would double-fire today 22", nextNoLead.get(Calendar.DAY_OF_MONTH)==22)

    // ---------- Scheduler: advanced recurrence ----------
    // Every 2 weeks on Mondays, anchored to Mon 17 Aug 2026 (an "on" week).
    val biweekly = TAlarm(7,0, List(7){ it==0 },
        recurrenceKind = TAlarm.KIND_EVERY_N_WEEKS, intervalWeeks = 2,
        anchorEpochDay = java.time.LocalDate.of(2026,8,17).toEpochDay())
    val tb1 = SchedulerLogic.nextTriggerMillis(biweekly, now)!!
    val cb1 = Calendar.getInstance().apply { timeInMillis = tb1 }
    check("every-2-weeks Monday is a Monday", cb1.get(Calendar.DAY_OF_WEEK)==Calendar.MONDAY)
    val tb2 = SchedulerLogic.nextTriggerMillis(biweekly,
        Calendar.getInstance().apply { timeInMillis = tb1 + 60_000L })!!
    check("every-2-weeks spacing is 14 days", (tb2 - tb1) / 86_400_000L == 14L)

    // Every day should never be more than one day out.
    val everyDay = TAlarm(7,0, List(7){true})
    val ted = Calendar.getInstance().apply {
        timeInMillis = SchedulerLogic.nextTriggerMillis(everyDay, now)!!
    }
    check("every-day from Sat 10:00 -> Sun 23", ted.get(Calendar.DAY_OF_MONTH)==23)

    // 1st Monday of the month.
    val firstMonday = TAlarm(7,0, List(7){false},
        recurrenceKind = TAlarm.KIND_MONTHLY_NTH_WEEKDAY, nthOfMonth = 1, weekdayOfMonth = 0)
    val cfm = Calendar.getInstance().apply {
        timeInMillis = SchedulerLogic.nextTriggerMillis(firstMonday, now)!!
    }
    check("1st Monday is a Monday in days 1..7",
        cfm.get(Calendar.DAY_OF_WEEK)==Calendar.MONDAY && cfm.get(Calendar.DAY_OF_MONTH) in 1..7)

    // Last Friday of the month.
    val lastFriday = TAlarm(7,0, List(7){false},
        recurrenceKind = TAlarm.KIND_MONTHLY_NTH_WEEKDAY,
        nthOfMonth = TAlarm.LAST_WEEK_OF_MONTH, weekdayOfMonth = 4)
    val clf = Calendar.getInstance().apply {
        timeInMillis = SchedulerLogic.nextTriggerMillis(lastFriday, now)!!
    }
    check("last Friday is a Friday in the final week",
        clf.get(Calendar.DAY_OF_WEEK)==Calendar.FRIDAY &&
            clf.get(Calendar.DAY_OF_MONTH) > clf.getActualMaximum(Calendar.DAY_OF_MONTH) - 7)

    // Day 31 must only land in 31-day months, walking a full year.
    val day31 = TAlarm(7,0, List(7){false},
        recurrenceKind = TAlarm.KIND_MONTHLY_DAY_OF_MONTH, dayOfMonth = 31)
    var probe = cal(2026,0,1,9,0)
    var day31Ok = true
    repeat(12) {
        val c = Calendar.getInstance().apply {
            timeInMillis = SchedulerLogic.nextTriggerMillis(day31, probe)!!
        }
        if (c.get(Calendar.DAY_OF_MONTH) != 31) day31Ok = false
        probe = Calendar.getInstance().apply { timeInMillis = c.timeInMillis + 60_000L }
    }
    check("day-31 only lands in 31-day months (12 hops)", day31Ok)

    // 5th Monday exists only in some months; the search must skip the others.
    val fifthMonday = TAlarm(7,0, List(7){false},
        recurrenceKind = TAlarm.KIND_MONTHLY_NTH_WEEKDAY, nthOfMonth = 5, weekdayOfMonth = 0)
    val c5 = Calendar.getInstance().apply {
        timeInMillis = SchedulerLogic.nextTriggerMillis(fifthMonday, now)!!
    }
    check("5th Monday is a Monday on day >= 29",
        c5.get(Calendar.DAY_OF_WEEK)==Calendar.MONDAY && c5.get(Calendar.DAY_OF_MONTH) >= 29)

    // ---------- Payload: offsets + page math + hex round trip ----------
    check("offsets sum to TOTAL_LEN",
        PayloadLogic.MAGIC.size + PayloadLogic.UUID_LEN + PayloadLogic.HMAC_LEN + 12 == PayloadLogic.TOTAL_LEN)
    check("UUID_OFFSET after magic", PayloadLogic.UUID_OFFSET == PayloadLogic.MAGIC.size)
    check("HMAC_OFFSET after uuid", PayloadLogic.HMAC_OFFSET == PayloadLogic.UUID_OFFSET + PayloadLogic.UUID_LEN)
    val wp = PayloadLogic.writePages(ByteArray(64))
    check("16 page writes", wp.size==16)
    check("first page = 4", wp.first().first==4)
    check("last page = 19", wp.last().first==19)

    // round-trip: build payload, chunk to pages, "read" in 16-byte blocks starting at 4,8,12,16, reassemble
    val uuid = ByteArray(16).also { SecureRandom().nextBytes(it) }
    val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
    val hwUid = ByteArray(7).also { SecureRandom().nextBytes(it) }
    val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key,"HmacSHA256")) }
    val hmac = mac.doFinal(hwUid + uuid)
    val payload = PayloadLogic.buildPayload(uuid, hmac)
    // emulate tag memory: each readPages(p) returns 16 bytes = pages p..p+3
    val pageData = mutableMapOf<Int, ByteArray>()
    for (p in intArrayOf(4,8,12,16)) {
        val blk = ByteArray(16)
        val startByte = (p-4)*4
        System.arraycopy(payload, startByte, blk, 0, 16)
        pageData[p] = blk
    }
    val readBack = PayloadLogic.readReassemble(pageData)
    with(PayloadLogic) {
        check("magic reads back", readBack.copyOfRange(0,4).contentEquals(MAGIC))
        val rUuid = readBack.copyOfRange(UUID_OFFSET, UUID_OFFSET+UUID_LEN)
        val rHmac = readBack.copyOfRange(HMAC_OFFSET, HMAC_OFFSET+HMAC_LEN)
        check("uuid round-trips", rUuid.contentEquals(uuid))
        check("hmac round-trips", rHmac.contentEquals(hmac))
        // verification: recompute HMAC(hwUid||uuid) constant-time compare
        val recomputed = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key,"HmacSHA256")) }.doFinal(hwUid + rUuid)
        check("HMAC verifies for genuine tag", MessageDigest.isEqual(recomputed, rHmac))
        // clone to different hardware UID must FAIL
        val cloneUid = ByteArray(7).also { SecureRandom().nextBytes(it) }
        val cloneRecomputed = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key,"HmacSHA256")) }.doFinal(cloneUid + rUuid)
        check("clone on different UID FAILS verification", !MessageDigest.isEqual(cloneRecomputed, rHmac))
        // hex round trip
        check("hex round-trips", uuid.toHex().hexToBytes().contentEquals(uuid))
        check("hex length 32", uuid.toHex().length==32)
    }

    println("\n== $pass passed, $fail failed ==")
    if (fail>0) kotlin.system.exitProcess(1)
}
