import '../../../shared/pigeon/messages.g.dart';
import '../presentation/alarm_provider.dart';

class AlarmEvents extends AlarmFlutterApi {
  AlarmEvents(this._provider);

  final AlarmProvider _provider;

  @override
  void onAlarmStateChanged(String alarmId, String state) {
    _provider.load();
  }
}
