// 桌宠栖架已移除（远程主机模式）：这些包装组件全部退化为纯透传，
// 不再注册任何栖架位置，也不绘制桌宠。

import 'package:flutter/widgets.dart';

/// 栖架种类。保留枚举值以兼容既有调用点。
enum PerchKind { composer, strip, dock, banner, plugin }

/// 栖架位置记录（桌宠已移除，不会再产生）。
@immutable
class PerchSpot {
  const PerchSpot(this.perch, this.rect);

  final PetPerchState perch;
  final Rect rect;

  PerchKind get kind => perch.widget.kind;
}

/// 栖架登记表：桌宠已移除，恒为空。
class PerchRegistry extends ChangeNotifier {
  final occupied = ValueNotifier<PerchKind?>(null);
  final leading = ValueNotifier<bool>(false);

  List<PerchSpot> spots(RenderBox stage) => const [];
  List<Rect> avoids(RenderBox stage) => const [];
  bool get covered => false;
}

/// 把 [registry] 挂到上下文；桌宠已移除，仅为兼容保留。
class PetPerchScope extends InheritedWidget {
  const PetPerchScope({super.key, required this.registry, required super.child});

  final PerchRegistry registry;

  static PerchRegistry? maybeOf(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<PetPerchScope>()?.registry;

  @override
  bool updateShouldNotify(PetPerchScope old) => old.registry != registry;
}

/// 栖架包装：纯透传。
class PetPerch extends StatefulWidget {
  const PetPerch({super.key, required this.kind, this.active = true, required this.child});

  final PerchKind kind;
  final bool active;
  final Widget child;

  @override
  State<PetPerch> createState() => PetPerchState();
}

class PetPerchState extends State<PetPerch> {
  @override
  Widget build(BuildContext context) => widget.child;
}

/// 让位包装：纯透传。
class PetAvoid extends StatefulWidget {
  const PetAvoid({super.key, this.active = true, required this.child});

  final bool active;
  final Widget child;

  @override
  State<PetAvoid> createState() => PetAvoidState();
}

class PetAvoidState extends State<PetAvoid> {
  @override
  Widget build(BuildContext context) => widget.child;
}

/// 遮挡包装：纯透传。
class PetCover extends StatefulWidget {
  const PetCover({super.key, this.active = true, required this.child});

  final bool active;
  final Widget child;

  @override
  State<PetCover> createState() => PetCoverState();
}

class PetCoverState extends State<PetCover> {
  @override
  Widget build(BuildContext context) => widget.child;
}
