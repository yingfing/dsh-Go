// 伙伴悬浮窗已移除（远程主机模式）。工坊依赖的存储装载入口保留为普通函数。

import 'dart:io';

import 'companion_pack.dart';

/// 装载伙伴存储（工坊依赖的入口）：伙伴已移除，返回临时目录里的空存储。
Future<CompanionPackStore> loadCompanionStore() async {
  final dir = await Directory.systemTemp.createTemp('companion-store-');
  return CompanionPackStore(Directory('${dir.path}/companion'));
}
