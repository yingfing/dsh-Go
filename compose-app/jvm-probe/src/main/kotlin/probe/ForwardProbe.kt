package probe

import io.github.yingfing.dshgo.data.DshConnection
import io.github.yingfing.dshgo.data.DshHost
import io.github.yingfing.dshgo.data.RemoteBootstrap
import io.github.yingfing.dshgo.data.SshTransport

/**
 * 端到端复刻 App openEngine 的 SSH 完整路径（逐阶段计时，任何一环阻塞都能立刻定位）：
 * SSH → 探测/拉起 → 本地转发（listen 必须立即返回）→ **在隧道上**登录 → RPC。
 * 用法: ForwardProbeKt <sshHost> <sshPort> <user> <远端引擎端口> <引擎token>
 */
fun main(args: Array<String>) {
    val sshHost = args.getOrNull(0) ?: "127.0.0.1"
    val sshPort = args.getOrNull(1)?.toInt() ?: 2222
    val user = args.getOrNull(2) ?: "nopass"
    val remoteEnginePort = args.getOrNull(3)?.toInt() ?: 3080
    val engineToken = args.getOrNull(4) ?: error("需要 engine token")

    val t0 = System.currentTimeMillis()
    fun elapse() = "[${System.currentTimeMillis() - t0}ms]"

    println("== [1] SSH 连接 $sshHost:$sshPort")
    val ssh = SshTransport(sshHost = sshHost, sshPort = sshPort, user = user)
    println("    ✅ 认证通过 ${elapse()}")

    println("== [2] 探测/拉起远端 dsh web（失败不阻断，用已知端口 $remoteEnginePort 继续验证转发）")
    val endpoint = runCatching {
        RemoteBootstrap.ensureRunning(ssh, "dsh web", 30) { line -> println("    [远端] $line") }
    }.getOrElse {
        println("    ⚠️ ${it.message?.take(80)}（远端未装 dsh，属预期）")
        RemoteBootstrap.Endpoint(remoteEnginePort, engineToken, reused = false, pid = null)
    }
    println("    ✅ endpoint: port=${endpoint.port} reused=${endpoint.reused} ${elapse()}")

    println("== [3] 本地端口转发（listen() 阻塞 bug 检测点：此行必须立刻打出来）")
    val localPort = ssh.localForward(endpoint.port)
    println("    ✅ localForward 已返回 127.0.0.1:$localPort → 127.0.0.1:${endpoint.port} ${elapse()}")

    println("== [4] **在隧道上**登录（App 同款：Host 头 + launch token）")
    val conn = DshConnection(
        DshHost(
            name = "t", baseUrl = "http://127.0.0.1:$localPort",
            launchToken = engineToken, hostHeader = "127.0.0.1:${endpoint.port}",
        )
    )
    val creds = conn.login()
    println("    ✅ 隧道登录成功 cookie=${creds.cookieName.take(24)}… ${elapse()}")

    println("== [5] RPC session/list 验证隧道双向通")
    val v = conn.rpc("session/list", org.json.JSONObject().put("_request", org.json.JSONObject()))
    println("    ✅ 响应 ${v.toString().take(50)}… ${elapse()}")

    println("== 全流程 ✅ App SSH 连接路径无阻塞")
    ssh.close(); conn.close()
}
