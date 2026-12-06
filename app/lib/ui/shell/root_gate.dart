import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart' show SchedulingPhase;
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../../l10n/l10n.dart';
import '../../launch/startup_trace.dart';
import '../../state/onboarding_state.dart';
import '../../state/settings_state.dart';
import '../theme/backdrop.dart';
import 'brand_mark.dart';
import '../theme/theme.dart';
import 'usage_upgrade_notice.dart';
import '../web/mode_home.dart';
import '../onboarding/onboarding_flow.dart';

/// App root: waits for settings to report in, then shows first-run onboarding
/// (a key) or the home shell. Remote-host only: the phone runs no engine of
/// its own, so there is nothing to auto-start.
class RootGate extends ConsumerStatefulWidget {
  const RootGate({super.key, this.home});

  /// Stands in for [ModeHome] (tests).
  @visibleForTesting
  final Widget? home;

  @override
  ConsumerState<RootGate> createState() => _RootGateState();
}

class _RootGateState extends ConsumerState<RootGate> {
  bool _decided = false;
  OnboardingStep? _step;

  @override
  Widget build(BuildContext context) {
    final settings = ref.watch(settingsProvider);
    final prefs = ref.watch(onboardingPrefsProvider);

    final Widget child;
    if (!settings.loaded || !prefs.loaded) {
      StartupTrace.mark('waiting: settings ${settings.loaded}, setup ${prefs.loaded}');
      child = const _Splash();
    } else {
      if (!_decided) {
        _decided = true;
        _step = initialOnboardingStep(
          hasApiKey: settings.hasApiKey,
          prefs: prefs,
        );
      }
      if (_step case final step?) {
        child = OnboardingFlow(step: step, onKeyDone: _afterKey);
      } else {
        child = UsageUpgradeNotice(child: widget.home ?? const ModeHome());
      }
    }
    return child;
  }

  void _afterKey() {
    ref.read(settingsProvider.notifier).reloadCredentials();
    if (mounted) setState(() => _step = null);
  }
}

/// The launch splash: brand mark fading in over the app backdrop.
class _Splash extends StatefulWidget {
  const _Splash();

  @override
  State<_Splash> createState() => _SplashState();
}

class _SplashState extends State<_Splash> {
  bool _visible = false;
  Timer? _timer;

  @override
  void initState() {
    super.initState();
    _timer = Timer(const Duration(milliseconds: 400), () {
      if (mounted) setState(() => _visible = true);
    });
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return AnnotatedRegion<SystemUiOverlayStyle>(
      value: dshSystemOverlay(Theme.of(context).brightness),
      child: AppBackdrop(
        child: Center(
          child: AnimatedOpacity(
            opacity: _visible ? 1 : 0,
            duration: AppMotion.of(context, AppMotion.slow),
            child: const BrandMark(size: 64, tile: true),
          ),
        ),
      ),
    );
  }
}

/// First-run pages, remote-only: a key is the only step that can block the
/// home; the look and what the app may do are always available from settings.
OnboardingStep? initialOnboardingStep({
  required bool hasApiKey,
  required OnboardingPrefs prefs,
}) {
  if (!hasApiKey && !prefs.keySkipped) return OnboardingStep.apiKey;
  return null;
}
