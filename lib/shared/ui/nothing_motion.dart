import 'package:flutter/material.dart';

/// Motion tokens in the 200-300ms band (inside the 400ms Doherty threshold).
abstract final class NothingMotion {
  static const quick = Duration(milliseconds: 140);

  static const standard = Duration(milliseconds: 220);

  static const emphasized = Duration(milliseconds: 280);

  /// Ten staggered items stay under 400ms.
  static const stagger = Duration(milliseconds: 35);

  /// Suppress spinners below this — most work finishes first; a flash reads as jank.
  static const spinnerDelay = Duration(milliseconds: 300);

  static const curve = Curves.easeOutCubic;
  static const curveIn = Curves.easeInCubic;

  static Duration of(BuildContext context, [Duration duration = standard]) =>
      MediaQuery.disableAnimationsOf(context) ? Duration.zero : duration;
}
