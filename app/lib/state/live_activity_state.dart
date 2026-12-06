// Keeps the live activity (lib/notify/live_activity.dart) fed: what the agent
// does, pushed to `dsh/notify` whenever it changes. The pet that used to feed
// it is gone with the on-device engine, so nothing is shown for now; the push
// plumbing stays for the native channel.

import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../notify/live_activity.dart';
import '../l10n/l10n.dart';
import 'android_features.dart';
import 'appearance_state.dart';
import 'notify_state.dart';

export '../notify/live_activity.dart';

/// What the live activity shows now; null: nothing.
final liveActivityProvider = Provider<LiveActivity?>((ref) => null);

/// What `dsh/notify` is told: off with notifications or the switch.
final livePushProvider = Provider<LivePush>((ref) {
  final enabled = ref.watch(notifyPrefsProvider.select((p) => p.enabled && p.live));
  return LivePush(enabled: enabled, activity: enabled ? ref.watch(liveActivityProvider) : null);
});

/// What iOS draws besides the [LivePush]: the theme's accent (light, dark).
typedef IosLive = ({LivePush push, int tint, int tintDark, bool canStop});

final iosLiveProvider = Provider<IosLive>((ref) {
  final push = ref.watch(livePushProvider);
  final accent = ref.watch(accentProvider);
  return (push: push, tint: accent.seed.toARGB32(), tintDark: accent.seedDark.toARGB32(), canStop: false);
});

/// Watch it to keep the live activity fed. Equal pushes are not sent twice.
final liveActivityBridgeProvider = Provider<void>((ref) {
  final os = ref.read(operatingSystemProvider);
  if (os == 'ios') {
    final sender = _IosLiveSender(ref);
    ref.listen<IosLive>(iosLiveProvider, (previous, next) {
      if (previous != next) sender.send(next);
    }, fireImmediately: true);
    return;
  }
  // Only OH owns an ordinary fallback here. Android keeps its original
  // native live-activity lifecycle and receives no extra disposal message.
  if (os == 'ohos') {
    final channel = ref.read(notifyChannelProvider);
    ref.onDispose(() => unawaited(channel.live(const LivePush(enabled: false))));
  }
  ref.listen<LivePush>(livePushProvider, (previous, next) {
    if (previous == next) return;
    unawaited(ref.read(notifyChannelProvider).live(next));
  }, fireImmediately: true);
});

/// One push at a time, in order.
class _IosLiveSender {
  _IosLiveSender(this.ref);

  final Ref ref;
  Future<void> _tail = Future.value();

  void send(IosLive live) => _tail = _tail.then((_) => _send(live)).catchError((Object _) {});

  Future<void> _send(IosLive live) async {
    if (!ref.mounted) return;
    final l10n = appL10n;
    await ref.read(notifyChannelProvider).liveWith(live.push, {
      'tint': live.tint,
      'tintDark': live.tintDark,
      'canStop': live.canStop,
      'labels': {'stop': l10n.liveStop, 'stale': l10n.liveStale},
    });
  }
}

/// What the phone offers; re-read with `ref.invalidate` when the app comes back.
final liveSystemStatusProvider = FutureProvider<LiveSystemStatus>(
  (ref) => ref.watch(notifyChannelProvider).liveStatus(),
);
