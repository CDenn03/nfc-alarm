# Pure-logic test harness

Standalone Kotlin that exercises the framework-free algorithms verbatim
(MathPuzzle, AlarmSession, AlarmLifecycle are compiled from the app;
SchedulerLogic and PayloadLogic mirror AlarmScheduler/NfcManager). No Android SDK
needed.

```bash
KOTLINC=/opt/android-studio/plugins/Kotlin/kotlinc/bin/kotlinc
$KOTLINC *.kt \
  ../android/app/src/main/kotlin/dev/cdenn/nearfield/alarm/MathPuzzle.kt \
  ../android/app/src/main/kotlin/dev/cdenn/nearfield/session/AlarmSession.kt \
  ../android/app/src/main/kotlin/dev/cdenn/nearfield/alarm/AlarmLifecycle.kt \
  -include-runtime -d test.jar
java -jar test.jar
```

Covers: puzzle expression == stated answer (200k cases), tag AND-logic,
durable session policy restore, snooze reset, fallback policy, concurrent queue,
stale fire rejection, tag-deletion dependency, one-shot re-arm guards,
one-shot/recurring next-trigger + weekday mapping, the post-fire double-fire
guard, advanced recurrence, and payload offset/hex round-trip incl.
hardware-UID-bound HMAC verify and clone rejection.
