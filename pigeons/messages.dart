// Run codegen after any change:
//   dart run pigeon --input pigeons/messages.dart

import 'package:pigeon/pigeon.dart';

@ConfigurePigeon(
  PigeonOptions(
    dartOut: 'lib/shared/pigeon/messages.g.dart',
    kotlinOut:
        'android/app/src/main/kotlin/dev/cdenn/nearfield/pigeon/Messages.g.kt',
    kotlinOptions: KotlinOptions(package: 'dev.cdenn.nearfield.pigeon'),
    dartPackageName: 'near_field',
  ),
)
class AlarmDto {
  AlarmDto({
    required this.id,
    required this.hour,
    required this.minute,
    required this.repeatDays,
    required this.enabled,
    required this.vibrate,
    required this.label,
    required this.requiredTagIds,
    required this.allowSnooze,
    required this.snoozeMinutes,
    required this.recurrenceKind,
    required this.intervalWeeks,
    required this.nthOfMonth,
    required this.weekdayOfMonth,
    required this.dayOfMonth,
    required this.anchorEpochDay,
    required this.skipDateEpochDay,
    required this.dismissPolicy,
    required this.soundVolume,
    required this.soundStartPosition,
    required this.soundEndPosition,
    required this.vibrationPattern,
    required this.vibrationIntensity,
    this.soundUri,
  });

  String id;
  int hour;
  int minute;
  List<bool?> repeatDays;
  bool enabled;
  bool vibrate;
  String label;
  List<String?> requiredTagIds; // app-UUIDs; AND logic
  bool allowSnooze;
  int snoozeMinutes;

  // 0 once, 1 weekly, 2 every N weeks, 3 nth weekday of month, 4 day of month.
  int recurrenceKind;
  int intervalWeeks; // kind 2; >= 1
  int nthOfMonth; // kind 3; 1..5, or -1 for last
  int weekdayOfMonth; // kind 3; 0..6, Monday-first
  int dayOfMonth; // kind 4; 1..31
  int anchorEpochDay; // kind 2 phase anchor; 0 = unset

  /// Local epoch day of one skipped occurrence; 0 = none. Alarm stays enabled.
  int skipDateEpochDay;

  /// 0 standard dismiss, 1 NFC required, 2 NFC + puzzle fallback, 3 puzzle only.
  int dismissPolicy;

  String? soundUri;
  double soundVolume; // 0.0..1.0
  double soundStartPosition; // 0.0..1.0
  double soundEndPosition; // 0.0..1.0
  /// 0 standard, 1 gentle, 2 urgent, 3 heartbeat, 4 crescendo, 5 pulse
  int vibrationPattern;
  double vibrationIntensity; // 0.0..1.0
}

class SoundSelection {
  SoundSelection({required this.uri, required this.displayName});
  String uri;
  String displayName;
}

class SoundItemDto {
  SoundItemDto({required this.uri, required this.title, required this.kind});
  String uri;
  String title;
  int kind; // 0 alarm, 1 notification, 2 ringtone
}

class TagDependencyDto {
  TagDependencyDto({required this.alarmId, required this.label});
  String alarmId;
  String label;
}

@HostApi()
abstract class AlarmHostApi {
  List<AlarmDto> getAlarms();
  void upsertAlarm(AlarmDto alarm);
  void deleteAlarm(String id);
  void setEnabled(String id, bool enabled);

  void skipNextOccurrence(String id);
  void clearSkipNext(String id);

  int nextTriggerEpochMillis(AlarmDto alarm);

  List<TagDependencyDto> alarmsRequiringTag(String uuid);

  @async
  SoundSelection? pickAlarmSound();
  String? displayNameForUri(String uri);

  List<SoundItemDto> listSounds();
  void previewSound(
    String uri,
    double volume,
    double startPosition,
    double endPosition,
  );
  void setPreviewVolume(double volume);
  /// 0..1 of full track duration while previewing; negative when idle.
  double previewPlaybackFraction();
  void stopSoundPreview();

  void testVibration(int patternCode, double intensity);
  void stopVibration();

  bool canScheduleExactAlarms();
  bool canUseFullScreenIntent();
  void openExactAlarmSettings();
  void openFullScreenIntentSettings();

  @async
  bool ensureNotificationPermission();
  void openNotificationSettings();

  String ping(String message);
}

class NfcTagDto {
  NfcTagDto({
    required this.uuid,
    required this.registeredAt,
    this.name,
    this.locationType,
  });
  String uuid;
  int registeredAt;
  String? name;
  String? locationType;
}

class NfcScanResult {
  NfcScanResult({
    required this.valid,
    required this.alreadyRegistered,
    this.uuid,
    this.errorMessage,
  });
  bool valid;
  bool alreadyRegistered;
  String? uuid;
  String? errorMessage;
}

@HostApi()
abstract class NfcHostApi {
  int nfcAvailability(); // 0 unsupported, 1 disabled, 2 ready
  void openNfcSettings();

  @async
  NfcTagDto beginTagRegistration(String? name, String? locationType);

  @async
  NfcScanResult beginTagScan();

  void cancelNfc();

  List<NfcTagDto> getTags();

  bool deleteTag(String uuid);
  void renameTag(String uuid, String name, String? locationType);
}

@FlutterApi()
abstract class AlarmFlutterApi {
  void onAlarmStateChanged(String alarmId, String state);
}
