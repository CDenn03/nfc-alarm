import '../pigeon/messages.g.dart';
import '../providers/alarm_provider.dart';

class AlarmEvents extends AlarmFlutterApi {
  AlarmEvents(this._provider);

  final AlarmProvider _provider;

  @override
  void onAlarmStateChanged(String alarmId, String state) {
    _provider.load();
  }
}
