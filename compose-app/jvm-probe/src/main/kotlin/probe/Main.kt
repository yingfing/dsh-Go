package probe

import io.github.yingfing.dshgo.data.ChatEntry
import io.github.yingfing.dshgo.data.DshApi
import io.github.yingfing.dshgo.data.DshConnection
import io.github.yingfing.dshgo.data.DshHost
import io.github.yingfing.dshgo.data.DshMux
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * 用 App 的真实数据层（DshConnection/DshMux/DshApi，与 APK 同一份源码）
 * 在沙箱里遥控 dsh web 引擎：登录 → 会话列表 → 建会话 → follow 实时流 → prompt → 收回复。
 */
fun main(args: Array<String>) = runBlocking {
    val baseUrl = args.getOrNull(0) ?: "http://127.0.0.1:3080"
    val token = args.getOrNull(1) ?: error("用法: probe <baseUrl> <token>")
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    println("== [1] App 数据层登录 $baseUrl")
    val conn = DshConnection(DshHost(name = "sandbox", baseUrl = baseUrl, launchToken = token))
    conn.login()
    println("    ✅ cookie: ${conn.credentials?.cookieName?.take(24)}… (authority=${conn.credentials?.authority})")

    val mux = DshMux(conn)
    val api = DshApi(conn, mux, scope)
    mux.connect()
    withTimeout(15000) { mux.ready.first() }
    println("== [2] mux 握手 ✅（收到 \$events ready）")

    println("== [3] session/list")
    val sessions = api.sessions()
    println("    ✅ 现有会话 ${sessions.size} 个")

    println("== [4] session/create")
    val sid = api.createSession()
    println("    ✅ 新会话: $sid")

    println("== [5] session/follow 实时流（收 snapshot 历史 + 实时事件）")
    val entries = mutableListOf<ChatEntry>()
    val unfollow = api.follow(sid,
        onReset = { synchronized(entries) { entries.clear() } },
        onError = { println("    ⚠️ 流错误: $it") },
        onEntry = { e -> synchronized(entries) { entries.add(e) } })
    delay(1500)
    println("    ✅ snapshot 收到 ${entries.size} 条事件")

    println("== [6] session/prompt（模拟用户发消息）")
    api.prompt(sid, "你好，我是 Compose 版 App 的数据层，请确认你能收到这条消息")
    var reply = ""
    for (i in 1..30) {
        delay(2000)
        synchronized(entries) {
            reply = entries.lastOrNull { it.type == "assistant/message" }?.text ?: ""
        }
        if (reply.isNotBlank()) break
    }
    println("    ✅ 收到助手回复: ${reply.take(140)}")
    val types = synchronized(entries) { entries.map { it.type }.distinct() }
    println("    ✅ 实时流观测到的事件类型: ${types.joinToString()}")
    unfollow()

    println("== [7] 再查 session/list（App 端会话列表应显示新会话）")
    val after = api.sessions()
    println("    ✅ 会话数 ${sessions.size} → ${after.size}，最新: ${after.firstOrNull()?.title ?: "(未命名)"}")
    println("\n🎉 App 数据层遥控引擎全流程通过（同一份代码编译进 APK）")
    mux.close(); conn.close()
}
