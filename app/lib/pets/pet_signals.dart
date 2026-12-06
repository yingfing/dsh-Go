// 本机桌宠/伙伴已移除（远程主机模式）。只保留其它功能依赖的 no-op 状态。

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'pet_pack.dart';
import 'pet_library.dart';

/// 聊天列表为桌宠保留的顶部留白：不再有桌宠，恒为 0。
final petHeadroomProvider = NotifierProvider<PetHeadroomController, double>(PetHeadroomController.new);

class PetHeadroomController extends Notifier<double> {
  @override
  double build() => 0;
}

/// 空状态页的鲸鱼插画是否让位给桌宠：恒为 false。
final petTakesWhaleProvider = Provider<bool>((ref) => false);

/// 桌宠占用会话焦点的状态：恒为 null。
class PetFocus {
  const PetFocus({required this.running});
  final bool running;
}

class PetFocusController extends Notifier<PetFocus?> {
  @override
  PetFocus? build() => null;
}

final petFocusProvider = NotifierProvider<PetFocusController, PetFocus?>(PetFocusController.new);

/// 桌宠待办：恒为空。
class PetPending {
  const PetPending({required this.label});
  final String label;
}

final petPendingProvider = Provider<List<PetPending>>((ref) => const []);

/// 按包 id 读取桌宠资源包（工坊刷新用）。
final petPackProvider = FutureProvider.family<PetPack, String>((ref, id) => ref.watch(petLibraryProvider).load(id));

/// 本机安装的桌宠包：恒为空列表。
class UserPetsController extends AsyncNotifier<List<PetPack>> {
  @override
  Future<List<PetPack>> build() async => const [];
}

final userPetsProvider = AsyncNotifierProvider<UserPetsController, List<PetPack>>(UserPetsController.new);
