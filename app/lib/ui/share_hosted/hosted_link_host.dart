// Hosted conversation links (`dshgo://go.dshtui.com/c/…`): the share-host
// feature is removed, so there is no handler to register them with. The
// registration seam stays so lib/links/app_links.dart keeps working; such a
// link now just gets the router's 「无法打开这个链接」.

import 'package:flutter/foundation.dart' show VoidCallback;

import '../../links/app_links.dart' show LinkRouter;

VoidCallback registerHostedLinks(LinkRouter router) => () {};
