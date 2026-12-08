import 'package:flutter/foundation.dart';

import '../../../shared/platform/native_channel.dart'
    show NativeChannel, TagDependency;
import '../../tags/domain/nfc_tag.dart';
import '../domain/alarm.dart';
import '../domain/sound_option.dart';

class AlarmProvider extends ChangeNotifier {
  AlarmProvider(this._channel);

  final NativeChannel _channel;

  List<Alarm> _alarms = const [];
  List<Alarm> get alarms => _alarms;

  bool _loading = false;
  bool get loading => _loading;

  Object? _loadError;
  Object? get loadError => _loadError;

  bool exactAlarmsOk = true;
  bool fullScreenIntentOk = true;
  bool notificationsOk = true;

  bool get hasPermissionWarning =>
      !fullScreenIntentOk || !notificationsOk || !exactAlarmsOk;

  Future<void> load() async {
    _loading = true;
    _loadError = null;
    notifyListeners();

    try {
      final results = await Future.wait([
        _channel.getAlarms(),
        _channel.canScheduleExact(),
        _channel.canUseFullScreenIntent(),
      ]);
      _alarms = (results[0] as List<Alarm>)..sort(_byStateThenTime);
      exactAlarmsOk = results[1] as bool;
      fullScreenIntentOk = results[2] as bool;
    } catch (error) {
      _loadError = error;
    } finally {
      _loading = false;
      notifyListeners();
    }
  }

  Future<void> ensureNotificationPermission() async {
    try {
      notificationsOk = await _channel.ensureNotificationPermission();
    } catch (_) {
      notificationsOk = false;
    }
    notifyListeners();
  }

  Future<List<NfcTag>> availableTags() => _channel.getTags();

  Future<NfcStatus> nfcAvailability() => _channel.nfcAvailability();

  Future<List<SoundOption>> listSounds() => _channel.listSounds();
  
  Future<void> previewSound(
    String uri, {
    double volume = 1.0,
    double startPosition = 0.0,
    double endPosition = 1.0,
  }) =>
      _channel.previewSound(
        uri,
        volume: volume,
        startPosition: startPosition,
        endPosition: endPosition,
      );

  Future<void> setPreviewVolume(double volume) =>
      _channel.setPreviewVolume(volume);

  Future<double> previewPlaybackFraction() =>
      _channel.previewPlaybackFraction();
  
  Future<void> stopSoundPreview() => _channel.stopSoundPreview();
  
  Future<void> testVibration(
    VibrationPattern pattern, {
    double intensity = 1.0,
  }) =>
      _channel.testVibration(pattern, intensity: intensity);

  Future<DateTime?> nextTrigger(Alarm alarm) => _channel.nextTrigger(alarm);

  Future<List<TagDependency>> alarmsRequiringTag(String uuid) =>
      _channel.alarmsRequiringTag(uuid);
  
  Future<void> stopVibration() => _channel.stopVibration();

  Future<void> save(Alarm alarm) async {
    await _channel.upsert(alarm);
    await load();
  }

  Future<void> delete(String id) async {
    await _channel.delete(id);
    await load();
  }

  Future<void> setEnabled(Alarm alarm, bool enabled) async {
    final previousAlarms = _alarms;
    _alarms = [
      for (final item in _alarms)
        if (item.id == alarm.id)
          // Re-enabling also clears a pending skip, matching the native side.
          item.copyWith(
            enabled: enabled,
            skipDateEpochDay: enabled ? 0 : item.skipDateEpochDay,
          )
        else
          item,
    ]..sort(_byStateThenTime);
    notifyListeners();

    try {
      await _channel.setEnabled(alarm.id, enabled);
    } catch (_) {
      _alarms = previousAlarms;
      exactAlarmsOk = await _channel.canScheduleExact();
      notifyListeners();
      rethrow;
    }

    await load();
  }

  Future<void> setSkipNext(Alarm alarm, bool skip) async {
    final previousAlarms = _alarms;
    var provisionalSkipDay = 0;
    if (skip) {
      final next = await nextTrigger(alarm);
      provisionalSkipDay = next == null
          ? todayEpochDay()
          : epochDayOfLocal(next);
    }
    // Optimistic: authoritative skip date comes back from load().
    _alarms = [
      for (final item in _alarms)
        if (item.id == alarm.id)
          item.copyWith(skipDateEpochDay: provisionalSkipDay)
        else
          item,
    ]..sort(_byStateThenTime);
    notifyListeners();

    try {
      if (skip) {
        await _channel.skipNextOccurrence(alarm.id);
      } else {
        await _channel.clearSkipNext(alarm.id);
      }
    } catch (_) {
      _alarms = previousAlarms;
      notifyListeners();
      rethrow;
    }

    await load();
  }

  static int _byStateThenTime(Alarm a, Alarm b) {
    final byState = a.sortRank.compareTo(b.sortRank);
    if (byState != 0) return byState;
    return a.minutesOfDay.compareTo(b.minutesOfDay);
  }

  Future<(String, String)?> pickSound() => _channel.pickSound();
  Future<String?> displayNameForUri(String uri) =>
      _channel.displayNameForUri(uri);

  Future<void> openExactAlarmSettings() => _channel.openExactAlarmSettings();
  Future<void> openFullScreenIntentSettings() =>
      _channel.openFullScreenIntentSettings();
  Future<void> openNotificationSettings() =>
      _channel.openNotificationSettings();
}
