import 'package:flutter/material.dart';

import 'nothing_motion.dart';

class SlidePageRoute<T> extends PageRouteBuilder<T> {
  SlidePageRoute({required this.builder})
      : super(
          pageBuilder: (context, animation, secondaryAnimation) =>
              builder(context),
          transitionDuration: NothingMotion.emphasized,
          reverseTransitionDuration: NothingMotion.standard,
          transitionsBuilder: (context, animation, secondaryAnimation, child) {
            if (MediaQuery.disableAnimationsOf(context)) {
              return child;
            }

            final curvedAnimation = CurvedAnimation(
              parent: animation,
              curve: NothingMotion.curve,
              reverseCurve: NothingMotion.curveIn,
            );

            return SlideTransition(
              position: Tween<Offset>(
                begin: const Offset(1.0, 0.0),
                end: Offset.zero,
              ).animate(curvedAnimation),
              child: FadeTransition(
                opacity: Tween<double>(begin: 0.0, end: 1.0).animate(
                  CurvedAnimation(
                    parent: animation,
                    curve: const Interval(0.0, 0.5, curve: Curves.easeOut),
                  ),
                ),
                child: child,
              ),
            );
          },
        );

  final WidgetBuilder builder;
}
