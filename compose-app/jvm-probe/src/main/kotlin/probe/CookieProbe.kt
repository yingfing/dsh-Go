package probe

import io.github.yingfing.dshgo.data.DshConnection
import io.github.yingfing.dshgo.data.DshHost

/** 验证 pastedCookie 登录路径：先用 token 登录拿真 cookie，再用它走 pastedCookie 登录。 */
fun main(args: Array<String>) {
    val baseUrl = args.getOrNull(0) ?: "http://127.0.0.1:3080"
    val token = args.getOrNull(1) ?: error("用法: CookieProbeKt <base> <token>")

    // 1. token 登录换取真实 cookie
    val c1 = DshConnection(DshHost(name = "t", baseUrl = baseUrl, launchToken = token))
    val creds = c1.login()
    println("token 登录 ✅ cookie=${creds.cookieName.take(20)}…")

    // 2. 用完整 cookie 串走 pastedCookie 登录
    val cookieStr = "${creds.cookieName}=${creds.cookieValue}"
    val c2 = DshConnection(DshHost(name = "p", baseUrl = baseUrl, pastedCookie = cookieStr))
    runCatching { c2.login() }
        .onSuccess { println("粘贴 cookie 登录 ✅（$cookieStr 前 40 字符验证通过）") }
        .onFailure { println("❌ 粘贴 cookie 登录失败: ${it.message}") }

    // 3. 无效 cookie 应报"已失效"
    val c3 = DshConnection(DshHost(name = "x", baseUrl = baseUrl, pastedCookie = "dsh-auth-fake=v1.invalid"))
    runCatching { c3.login() }
        .onSuccess { println("⚠️ 无效 cookie 竟然通过") }
        .onFailure { println("无效 cookie 正确拒绝 ✅ (${it.message})") }
    c1.close(); c2.close(); c3.close()
}
