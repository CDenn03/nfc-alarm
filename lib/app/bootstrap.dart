import 'package:flutter/widgets.dart';

import '../features/alarms/data/alarm_events.dart';
import '../features/alarms/presentation/alarm_provider.dart';
import '../features/tags/presentation/tag_provider.dart';
import '../shared/pigeon/messages.g.dart';
import '../shared/platform/native_channel.dart';
import 'app.dart';

void bootstrap() {
  WidgetsFlutterBinding.ensureInitialized();

  final nativeChannel = NativeChannel();
  final alarmProvider = AlarmProvider(nativeChannel);
  final tagProvider = TagProvider(nativeChannel);

  AlarmFlutterApi.setUp(AlarmEvents(alarmProvider));
  runApp(NfcAlarmApp(alarmProvider: alarmProvider, tagProvider: tagProvider));
}
