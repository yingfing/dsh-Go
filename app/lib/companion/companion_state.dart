// 伙伴/桌宠已移除（远程主机模式）。只保留会话列表过滤所需的 no-op 判定。

import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../state/hosts_state.dart';

/// 伙伴会话过滤器：伙伴已移除，任何会话都不再属于伙伴小屋。
final companionSessionFilterProvider = Provider<bool Function(HostRef host, String sessionId)>((ref) {
  return (host, sessionId) => false;
});

/// 伙伴会话装载器：伙伴已移除，ready 立即完成。
class CompanionSessionsController extends Notifier<void> {
  @override
  void build() {}

  Future<void> get ready => Future.value();
}

final companionSessionsProvider = NotifierProvider<CompanionSessionsController, void>(CompanionSessionsController.new);
