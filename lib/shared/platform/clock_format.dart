import 'package:flutter/material.dart';

/// `null` follows the device setting; display-only, not persisted (no settings store yet). Alarms stay 24h hour/minute.
final ValueNotifier<bool?> clockFormatOverride = ValueNotifier<bool?>(null);

bool use24HourFormatOf(BuildContext context) =>
    clockFormatOverride.value ?? MediaQuery.alwaysUse24HourFormatOf(context);

int hour12Of(int hour24) {
  final hour = hour24 % 12;
  return hour == 0 ? 12 : hour;
}

int hour24Of(int hour12, {required bool pm}) {
  final base = hour12 % 12;
  return pm ? base + 12 : base;
}

bool isPm(int hour24) => hour24 >= 12;

String formatClockDigits(int hour, int minute, {required bool use24Hour}) {
  final displayHour = use24Hour ? hour : hour12Of(hour);
  return '${displayHour.toString().padLeft(2, '0')}'
      ':${minute.toString().padLeft(2, '0')}';
}

String? clockSuffix(int hour, {required bool use24Hour}) =>
    use24Hour ? null : (isPm(hour) ? 'PM' : 'AM');

String formatClock(int hour, int minute, {required bool use24Hour}) {
  final digits = formatClockDigits(hour, minute, use24Hour: use24Hour);
  final suffix = clockSuffix(hour, use24Hour: use24Hour);
  return suffix == null ? digits : '$digits $suffix';
}
