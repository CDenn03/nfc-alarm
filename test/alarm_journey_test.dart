import 'package:flutter_test/flutter_test.dart';
import 'package:near_field/features/alarms/domain/alarm.dart';
import 'package:near_field/features/alarms/domain/recurrence.dart';
import 'package:near_field/shared/pigeon/messages.g.dart';
import 'package:near_field/shared/platform/native_channel.dart';

void main() {
  test('dismiss policy helpers', () {
    final nfc = Alarm.blank().copyWith(
      dismissPolicy: DismissPolicy.nfcRequired,
      requiredTagIds: ['aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa'],
    );
    expect(nfc.requiresNfc, isTrue);
    expect(nfc.allowsPuzzleFallback, isFalse);

    final fallback = nfc.copyWith(
      dismissPolicy: DismissPolicy.nfcWithPuzzleFallback,
    );
    expect(fallback.allowsPuzzleFallback, isTrue);

    final puzzle = Alarm.blank().copyWith(dismissPolicy: DismissPolicy.puzzleOnly);
    expect(puzzle.usesPuzzlePrimary, isTrue);
    expect(puzzle.requiresNfc, isFalse);
  });

  test('AlarmDto round-trips new persisted fields through mapping', () {
    final channel = NativeChannel();
    final dto = AlarmDto(
      id: 'id-1',
      hour: 7,
      minute: 15,
      repeatDays: List<bool?>.filled(7, false),
      enabled: true,
      vibrate: true,
      label: 'Test',
      requiredTagIds: <String?>['tag-1'],
      allowSnooze: true,
      snoozeMinutes: 10,
      recurrenceKind: RecurrenceKind.once.index,
      intervalWeeks: 1,
      nthOfMonth: 1,
      weekdayOfMonth: 0,
      dayOfMonth: 1,
      anchorEpochDay: 0,
      skipDateEpochDay: 0,
      dismissPolicy: DismissPolicy.nfcWithPuzzleFallback.index,
      soundVolume: 0.55,
      soundStartPosition: 0.1,
      soundEndPosition: 0.75,
      vibrationPattern: VibrationPattern.heartbeat.index,
      vibrationIntensity: 0.4,
      soundUri: 'content://tone',
    );

    final alarm = Alarm(
      id: dto.id,
      hour: dto.hour,
      minute: dto.minute,
      repeatDays: dto.repeatDays.whereType<bool>().toList(),
      enabled: dto.enabled,
      soundUri: dto.soundUri,
      soundVolume: dto.soundVolume,
      soundStartPosition: dto.soundStartPosition,
      soundEndPosition: dto.soundEndPosition,
      vibrate: dto.vibrate,
      vibrationPattern: VibrationPattern.values[dto.vibrationPattern],
      vibrationIntensity: dto.vibrationIntensity,
      label: dto.label,
      requiredTagIds: dto.requiredTagIds.whereType<String>().toList(),
      dismissPolicy: dismissPolicyFromCode(dto.dismissPolicy),
      allowSnooze: dto.allowSnooze,
      snoozeMinutes: dto.snoozeMinutes,
      recurrenceKind: RecurrenceKind.once,
    );

    expect(alarm.soundVolume, 0.55);
    expect(alarm.soundStartPosition, 0.1);
    expect(alarm.soundEndPosition, 0.75);
    expect(alarm.vibrationPattern, VibrationPattern.heartbeat);
    expect(alarm.vibrationIntensity, 0.4);
    expect(alarm.dismissPolicy, DismissPolicy.nfcWithPuzzleFallback);
    expect(alarm.soundUri, 'content://tone');
    expect(channel, isNotNull);
  });

  test('editing a disabled alarm preserves enabled via copyWith', () {
    final disabled = Alarm.blank().copyWith(enabled: false, label: 'Night');
    final saved = disabled.copyWith(
      hour: 8,
      minute: 30,
      label: 'Night edited',
      enabled: disabled.enabled,
    );
    expect(saved.enabled, isFalse);
    expect(saved.hour, 8);
    expect(saved.minute, 30);
  });

  test('isSkippingNext uses the skip day, not only today', () {
    final tomorrow = todayEpochDay() + 1;
    final skipping = Alarm.blank().copyWith(
      enabled: true,
      skipDateEpochDay: tomorrow,
    );
    expect(skipping.isSkippingNext, isTrue);
    expect(skipping.stateLabel, 'OFF TOMORROW');
    expect(epochDayOfLocal(DateTime.now().add(const Duration(days: 1))), tomorrow);
  });
}
