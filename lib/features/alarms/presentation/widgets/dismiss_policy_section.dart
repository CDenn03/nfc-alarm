import 'package:flutter/material.dart';

import '../../../../shared/ui/nothing_colors.dart';
import '../../../../shared/ui/nothing_typography.dart';
import '../../../../shared/ui/nothing_ui.dart';
import '../../../tags/domain/nfc_tag.dart';
import '../../domain/alarm.dart';

class DismissPolicySection extends StatelessWidget {
  const DismissPolicySection({
    super.key,
    required this.dismissPolicy,
    required this.tags,
    required this.tagsLoaded,
    required this.requiredTagIds,
    required this.nfcStatus,
    required this.onPolicyChanged,
    required this.onToggleTag,
  });

  final DismissPolicy dismissPolicy;
  final List<NfcTag> tags;
  final bool tagsLoaded;
  final Set<String> requiredTagIds;
  final NfcStatus nfcStatus;
  final ValueChanged<DismissPolicy> onPolicyChanged;
  final ValueChanged<String> onToggleTag;

  bool get _needsTags =>
      dismissPolicy == DismissPolicy.nfcRequired ||
      dismissPolicy == DismissPolicy.nfcWithPuzzleFallback;

  Widget _tagSelector() {
    if (!tagsLoaded) {
      return const Padding(
        padding: EdgeInsets.symmetric(vertical: 8),
        child: LinearProgressIndicator(),
      );
    }
    if (tags.isEmpty) {
      return Container(
        width: double.infinity,
        padding: const EdgeInsets.all(16),
        decoration: BoxDecoration(
          color: NothingColors.canvas,
          borderRadius: BorderRadius.circular(NothingGeometry.radiusMedium),
        ),
        child: Text(
          'No tags registered yet. Add some from the NFC tags screen, then assign them here.',
          style: NothingTypography.bodySmall.copyWith(
            color: NothingColors.inkMuted,
          ),
        ),
      );
    }
    return Wrap(
      spacing: 8,
      runSpacing: 8,
      children: [
        for (final tag in tags)
          NothingChoicePill(
            label: tag.displayName,
            icon: Icons.nfc,
            selected: requiredTagIds.contains(tag.uuid),
            onTap: () => onToggleTag(tag.uuid),
          ),
      ],
    );
  }

  @override
  Widget build(BuildContext context) {
    return NothingPanel(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          NothingSectionLabel(
            'Dismiss protocol',
            trailing: dismissPolicyLabel(dismissPolicy),
          ),
          const SizedBox(height: 12),
          Text(
            dismissPolicyDescription(dismissPolicy),
            style: NothingTypography.bodySmall.copyWith(
              color: NothingColors.inkMuted,
            ),
          ),
          const SizedBox(height: 14),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              for (final policy in DismissPolicy.values)
                NothingChoicePill(
                  label: dismissPolicyLabel(policy).toUpperCase(),
                  selected: dismissPolicy == policy,
                  onTap: () => onPolicyChanged(policy),
                ),
            ],
          ),
          if (_needsTags) ...[
            const SizedBox(height: 16),
            Text(
              'Required tags (every selected tag must be tapped):',
              style: NothingTypography.bodySmall.copyWith(
                color: NothingColors.inkMuted,
              ),
            ),
            if (nfcStatus != NfcStatus.ready) ...[
              const SizedBox(height: 10),
              Text(
                nfcStatus == NfcStatus.disabled
                    ? 'Warning: NFC is turned off on this device.'
                    : 'Warning: this device has no NFC hardware.',
                style: NothingTypography.bodySmall.copyWith(
                  color: NothingColors.red,
                ),
              ),
            ],
            const SizedBox(height: 12),
            _tagSelector(),
          ],
          if (dismissPolicy == DismissPolicy.nfcWithPuzzleFallback) ...[
            const SizedBox(height: 12),
            Text(
              'Solving the math puzzle is an alternate dismissal route and will be recorded as fallback use.',
              style: NothingTypography.bodySmall.copyWith(
                color: NothingColors.inkMuted,
              ),
            ),
          ],
        ],
      ),
    );
  }
}
