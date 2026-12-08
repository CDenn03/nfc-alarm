import 'package:flutter/material.dart';

import '../features/alarms/presentation/alarm_list_screen.dart';
import '../features/alarms/presentation/alarm_provider.dart';
import '../features/tags/presentation/tag_provider.dart';
import '../shared/platform/clock_format.dart';
import '../shared/ui/nothing_theme.dart';

class NfcAlarmApp extends StatelessWidget {
  const NfcAlarmApp({
    super.key,
    required this.alarmProvider,
    required this.tagProvider,
  });

  final AlarmProvider alarmProvider;
  final TagProvider tagProvider;

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'Near Field',
      debugShowCheckedModeBanner: false,
      theme: NothingTheme.light,
      home: ValueListenableBuilder<bool?>(
        valueListenable: clockFormatOverride,
        builder: (context, _, _) => AlarmListScreen(
          alarmProvider: alarmProvider,
          tagProvider: tagProvider,
        ),
      ),
    );
  }
}
