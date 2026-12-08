import 'package:flutter/material.dart';

import '../../../../shared/ui/nothing_colors.dart';
import '../../../../shared/ui/nothing_typography.dart';
import '../../../../shared/ui/nothing_ui.dart';
import '../../domain/recurrence.dart';

class RecurrenceControls extends StatelessWidget {
  const RecurrenceControls({
    super.key,
    required this.kind,
    required this.repeatDays,
    required this.intervalWeeks,
    required this.nthOfMonth,
    required this.weekdayOfMonth,
    required this.dayOfMonth,
    required this.scheduleSummary,
    required this.onKindChanged,
    required this.onRepeatDaysChanged,
    required this.onIntervalWeeksChanged,
    required this.onNthOfMonthChanged,
    required this.onWeekdayOfMonthChanged,
    required this.onDayOfMonthChanged,
  });

  final RecurrenceKind kind;
  final List<bool> repeatDays;
  final int intervalWeeks;
  final int nthOfMonth;
  final int weekdayOfMonth;
  final int dayOfMonth;
  final String scheduleSummary;
  final ValueChanged<RecurrenceKind> onKindChanged;
  final ValueChanged<List<bool>> onRepeatDaysChanged;
  final ValueChanged<int> onIntervalWeeksChanged;
  final ValueChanged<int> onNthOfMonthChanged;
  final ValueChanged<int> onWeekdayOfMonthChanged;
  final ValueChanged<int> onDayOfMonthChanged;

  bool _isPreset(List<int> indices) {
    for (var i = 0; i < 7; i++) {
      if (repeatDays[i] != indices.contains(i)) return false;
    }
    return true;
  }

  void _applyPreset(List<bool> days) {
    onRepeatDaysChanged(List<bool>.from(days));
    onKindChanged(RecurrenceKind.weekly);
  }

  Widget _weekdayRail() => NothingWeekdayRail(
        selected: repeatDays,
        onToggle: (index) {
          final next = List<bool>.from(repeatDays);
          next[index] = !next[index];
          onRepeatDaysChanged(next);
        },
      );

  List<Widget> _kindDetails() {
    switch (kind) {
      case RecurrenceKind.once:
        return [
          const SizedBox(height: 14),
          Text(
            'Rings once at the next occurrence of this time.',
            style: NothingTypography.bodySmall.copyWith(
              color: NothingColors.inkMuted,
            ),
          ),
        ];

      case RecurrenceKind.weekly:
        return [
          const SizedBox(height: 16),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              NothingChoicePill(
                label: 'EVERY DAY',
                selected: repeatDays.every((day) => day),
                onTap: () => _applyPreset(List<bool>.filled(7, true)),
              ),
              NothingChoicePill(
                label: 'WEEKDAYS',
                selected: _isPreset(const [0, 1, 2, 3, 4]),
                onTap: () => _applyPreset(const [
                  true,
                  true,
                  true,
                  true,
                  true,
                  false,
                  false,
                ]),
              ),
              NothingChoicePill(
                label: 'WEEKENDS',
                selected: _isPreset(const [5, 6]),
                onTap: () => _applyPreset(const [
                  false,
                  false,
                  false,
                  false,
                  false,
                  true,
                  true,
                ]),
              ),
            ],
          ),
          const SizedBox(height: 14),
          _weekdayRail(),
        ];

      case RecurrenceKind.everyNWeeks:
        return [
          const SizedBox(height: 16),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              for (final weeks in kIntervalWeekOptions)
                NothingChoicePill(
                  label: '$weeks WEEKS',
                  selected: intervalWeeks == weeks,
                  onTap: () => onIntervalWeeksChanged(weeks),
                ),
            ],
          ),
          const SizedBox(height: 14),
          _weekdayRail(),
          const SizedBox(height: 12),
          Text(
            'Counted from the week this alarm is saved.',
            style: NothingTypography.bodySmall.copyWith(
              color: NothingColors.inkMuted,
            ),
          ),
        ];

      case RecurrenceKind.monthlyNthWeekday:
        return [
          const SizedBox(height: 16),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              for (final nth in kNthOptions)
                NothingChoicePill(
                  label: nthLabel(nth).toUpperCase(),
                  selected: nthOfMonth == nth,
                  onTap: () => onNthOfMonthChanged(nth),
                ),
            ],
          ),
          const SizedBox(height: 14),
          NothingWeekdayRail(
            selected: [for (var i = 0; i < 7; i++) i == weekdayOfMonth],
            onToggle: onWeekdayOfMonthChanged,
          ),
          const SizedBox(height: 12),
          Text(
            'Months without this occurrence are skipped.',
            style: NothingTypography.bodySmall.copyWith(
              color: NothingColors.inkMuted,
            ),
          ),
        ];

      case RecurrenceKind.monthlyDayOfMonth:
        return [
          const SizedBox(height: 16),
          SizedBox(
            height: 48,
            child: ListView.separated(
              scrollDirection: Axis.horizontal,
              itemCount: 31,
              separatorBuilder: (_, _) => const SizedBox(width: 8),
              itemBuilder: (context, index) {
                final day = index + 1;
                return NothingChoicePill(
                  label: '$day',
                  selected: dayOfMonth == day,
                  onTap: () => onDayOfMonthChanged(day),
                );
              },
            ),
          ),
          const SizedBox(height: 12),
          Text(
            dayOfMonth > 28
                ? 'Months shorter than this date are skipped.'
                : 'Rings on the ${ordinalDay(dayOfMonth)} of every month.',
            style: NothingTypography.bodySmall.copyWith(
              color: NothingColors.inkMuted,
            ),
          ),
        ];
    }
  }

  @override
  Widget build(BuildContext context) {
    return NothingPanel(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          NothingSectionLabel('Repeat', trailing: scheduleSummary),
          const SizedBox(height: 16),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              for (final entry in const <(RecurrenceKind, String)>[
                (RecurrenceKind.once, 'ONCE'),
                (RecurrenceKind.weekly, 'WEEKLY'),
                (RecurrenceKind.everyNWeeks, 'EVERY N WEEKS'),
                (RecurrenceKind.monthlyNthWeekday, 'NTH WEEKDAY'),
                (RecurrenceKind.monthlyDayOfMonth, 'DAY OF MONTH'),
              ])
                NothingChoicePill(
                  label: entry.$2,
                  selected: kind == entry.$1,
                  onTap: () => onKindChanged(entry.$1),
                ),
            ],
          ),
          ..._kindDetails(),
        ],
      ),
    );
  }
}
