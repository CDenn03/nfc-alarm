import '../../features/alarms/domain/alarm.dart';
import '../../features/alarms/domain/recurrence.dart';
import '../../features/alarms/domain/sound_option.dart';
import '../../features/tags/domain/nfc_tag.dart';
import '../pigeon/messages.g.dart';

class TagDependency {
  const TagDependency({required this.alarmId, required this.label});
  final String alarmId;
  final String label;
}

class NativeChannel {
  NativeChannel() : _alarm = AlarmHostApi(), _nfc = NfcHostApi();

  final AlarmHostApi _alarm;
  final NfcHostApi _nfc;

  Future<List<Alarm>> getAlarms() async {
    final dtos = await _alarm.getAlarms();
    return dtos.whereType<AlarmDto>().map(_toDomainAlarm).toList();
  }

  Future<void> upsert(Alarm alarm) => _alarm.upsertAlarm(_toDtoAlarm(alarm));
  Future<void> delete(String id) => _alarm.deleteAlarm(id);
  Future<void> setEnabled(String id, bool enabled) =>
      _alarm.setEnabled(id, enabled);
  Future<void> skipNextOccurrence(String id) => _alarm.skipNextOccurrence(id);
  Future<void> clearSkipNext(String id) => _alarm.clearSkipNext(id);

  Future<DateTime?> nextTrigger(Alarm alarm) async {
    final millis = await _alarm.nextTriggerEpochMillis(_toDtoAlarm(alarm));
    if (millis <= 0) return null;
    return DateTime.fromMillisecondsSinceEpoch(millis);
  }

  Future<List<TagDependency>> alarmsRequiringTag(String uuid) async {
    final rows = await _alarm.alarmsRequiringTag(uuid);
    return rows
        .whereType<TagDependencyDto>()
        .map((d) => TagDependency(alarmId: d.alarmId, label: d.label))
        .toList();
  }

  Future<(String, String)?> pickSound() async {
    final sel = await _alarm.pickAlarmSound();
    if (sel == null) return null;
    return (sel.uri, sel.displayName);
  }

  Future<String?> displayNameForUri(String uri) =>
      _alarm.displayNameForUri(uri);

  Future<List<SoundOption>> listSounds() async {
    final items = await _alarm.listSounds();
    return items
        .whereType<SoundItemDto>()
        .map(
          (item) => SoundOption(
            uri: item.uri,
            title: item.title,
            kind: soundKindFromCode(item.kind),
          ),
        )
        .toList();
  }

  Future<void> previewSound(
    String uri, {
    double volume = 1.0,
    double startPosition = 0.0,
    double endPosition = 1.0,
  }) =>
      _alarm.previewSound(uri, volume, startPosition, endPosition);

  Future<void> setPreviewVolume(double volume) =>
      _alarm.setPreviewVolume(volume);

  Future<double> previewPlaybackFraction() => _alarm.previewPlaybackFraction();

  Future<void> stopSoundPreview() => _alarm.stopSoundPreview();

  Future<void> testVibration(
    VibrationPattern pattern, {
    double intensity = 1.0,
  }) =>
      _alarm.testVibration(pattern.index, intensity);

  Future<void> stopVibration() => _alarm.stopVibration();

  Future<bool> canScheduleExact() => _alarm.canScheduleExactAlarms();
  Future<bool> canUseFullScreenIntent() => _alarm.canUseFullScreenIntent();
  Future<void> openExactAlarmSettings() => _alarm.openExactAlarmSettings();
  Future<void> openFullScreenIntentSettings() =>
      _alarm.openFullScreenIntentSettings();
  Future<bool> ensureNotificationPermission() =>
      _alarm.ensureNotificationPermission();
  Future<void> openNotificationSettings() => _alarm.openNotificationSettings();

  Future<NfcStatus> nfcAvailability() async =>
      nfcStatusFromCode(await _nfc.nfcAvailability());
  Future<void> openNfcSettings() => _nfc.openNfcSettings();

  Future<NfcTag> registerTag({String? name, String? locationType}) async =>
      _toDomainTag(await _nfc.beginTagRegistration(name, locationType));

  Future<NfcScan> scanTag() async {
    final r = await _nfc.beginTagScan();
    return NfcScan(
      valid: r.valid,
      alreadyRegistered: r.alreadyRegistered,
      uuid: r.uuid,
      errorMessage: r.errorMessage,
    );
  }

  Future<void> cancelNfc() => _nfc.cancelNfc();

  Future<List<NfcTag>> getTags() async {
    final dtos = await _nfc.getTags();
    return dtos.whereType<NfcTagDto>().map(_toDomainTag).toList();
  }

  Future<bool> deleteTag(String uuid) => _nfc.deleteTag(uuid);
  Future<void> renameTag(String uuid, String name, String? locationType) =>
      _nfc.renameTag(uuid, name, locationType);

  Alarm _toDomainAlarm(AlarmDto d) => Alarm(
        id: d.id,
        hour: d.hour,
        minute: d.minute,
        repeatDays: d.repeatDays.whereType<bool>().toList(),
        enabled: d.enabled,
        soundUri: d.soundUri,
        soundVolume: d.soundVolume,
        soundStartPosition: d.soundStartPosition,
        soundEndPosition: d.soundEndPosition,
        vibrate: d.vibrate,
        vibrationPattern: VibrationPattern.values[
            d.vibrationPattern.clamp(0, VibrationPattern.values.length - 1)],
        vibrationIntensity: d.vibrationIntensity,
        label: d.label,
        requiredTagIds: d.requiredTagIds.whereType<String>().toList(),
        dismissPolicy: dismissPolicyFromCode(d.dismissPolicy),
        allowSnooze: d.allowSnooze,
        snoozeMinutes: d.snoozeMinutes,
        recurrenceKind: recurrenceKindFromCode(d.recurrenceKind),
        intervalWeeks: d.intervalWeeks,
        nthOfMonth: d.nthOfMonth,
        weekdayOfMonth: d.weekdayOfMonth,
        dayOfMonth: d.dayOfMonth,
        anchorEpochDay: d.anchorEpochDay,
        skipDateEpochDay: d.skipDateEpochDay,
      );

  AlarmDto _toDtoAlarm(Alarm a) => AlarmDto(
        id: a.id,
        hour: a.hour,
        minute: a.minute,
        repeatDays: a.repeatDays,
        enabled: a.enabled,
        vibrate: a.vibrate,
        label: a.label,
        requiredTagIds: a.requiredTagIds,
        allowSnooze: a.allowSnooze,
        snoozeMinutes: a.snoozeMinutes,
        recurrenceKind: a.recurrenceKind.index,
        intervalWeeks: a.intervalWeeks,
        nthOfMonth: a.nthOfMonth,
        weekdayOfMonth: a.weekdayOfMonth,
        dayOfMonth: a.dayOfMonth,
        anchorEpochDay: a.anchorEpochDay,
        skipDateEpochDay: a.skipDateEpochDay,
        dismissPolicy: a.dismissPolicy.index,
        soundVolume: a.soundVolume,
        soundStartPosition: a.soundStartPosition,
        soundEndPosition: a.soundEndPosition,
        vibrationPattern: a.vibrationPattern.index,
        vibrationIntensity: a.vibrationIntensity,
        soundUri: a.soundUri,
      );

  NfcTag _toDomainTag(NfcTagDto d) => NfcTag(
        uuid: d.uuid,
        registeredAt: DateTime.fromMillisecondsSinceEpoch(d.registeredAt),
        name: d.name,
        locationType: d.locationType,
      );
}
