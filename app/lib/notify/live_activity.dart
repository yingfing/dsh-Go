// The live activity (native: android/.../notify/LiveActivity.kt): one ongoing
// notification Android 16 promotes to a Live Update — the status bar chip, the
// top of the shade, the lock screen — and HyperOS, ColorOS and MagicOS draw in
// their islands.
//
// The on-device engine (and with it the pet whose mood and picture fed this
// activity) is removed; the [LiveActivity] type and the push plumbing stay so
// the native channel keeps working.

import 'package:flutter/foundation.dart';

enum LiveKind { running, waiting, done, failed }

/// Where a tap on the activity opens.
@immutable
class LiveTarget {
  const LiveTarget(this.host, this.sessionId);

  final String host;
  final String sessionId;

  Map<String, Object?> toMap() => {'host': host, 'sessionId': sessionId};

  @override
  bool operator ==(Object other) => other is LiveTarget && other.host == host && other.sessionId == sessionId;

  @override
  int get hashCode => Object.hash(host, sessionId);
}

/// What the live activity says. Equal values are not pushed again.
@immutable
class LiveActivity {
  const LiveActivity({
    required this.kind,
    required this.title,
    required this.text,
    required this.chip,
    required this.publicText,
    this.since,
    this.target,
    this.eventId,
  });

  final LiveKind kind;

  /// The conversation's title, masked.
  final String title;
  final String text;

  /// A word or two for the chip and the island.
  final String chip;

  /// The lock screen's line when it hides sensitive content.
  final String publicText;

  /// When the run started: the chip counts up from it.
  final DateTime? since;

  /// The conversation a tap opens.
  final LiveTarget? target;

  /// The request it waits on.
  final String? eventId;

  Map<String, Object?> toMap() => {
    'kind': kind.name,
    'title': title,
    'text': text,
    'chip': chip,
    'publicText': publicText,
    'sinceMs': ?since?.millisecondsSinceEpoch,
    if (target case final target?) ...target.toMap(),
    'eventId': ?eventId,
  };

  @override
  bool operator ==(Object other) =>
      other is LiveActivity &&
      other.kind == kind &&
      other.title == title &&
      other.text == text &&
      other.chip == chip &&
      other.publicText == publicText &&
      other.since == since &&
      other.target == target &&
      other.eventId == eventId;

  @override
  int get hashCode => Object.hash(kind, title, text, chip, publicText, since, target, eventId);

  @override
  String toString() => 'LiveActivity(${kind.name} "$title" · $text)';
}
