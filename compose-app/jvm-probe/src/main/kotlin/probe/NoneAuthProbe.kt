package probe

import io.github.yingfing.dshgo.data.RemoteBootstrap
import io.github.yingfing.dshgo.data.SshTransport

/**
 * 免密 SSH 验证：无密码、无私钥，走 SshTransport 的 none / 空密码回退路径。
 * 用法: probe-none <sshHost> <port> <user>
 */
fun main(args: Array<String>) {
    val host = args.getOrNull(0) ?: "127.0.0.1"
    val port = args.getOrNull(1)?.toInt() ?: 2222
    val user = args.getOrNull(2) ?: "nopass"

    println("== [1] 免密连接 $host:$port 用户=$user（密码/私钥均为空）")
    val ssh = SshTransport(sshHost = host, sshPort = port, user = user)
    try {
        println("    ✅ 认证通过，指纹: ${ssh.fingerprint.take(16)}…")

        println("== [2] exec 探测 dsh web")
        val probe = ssh.exec(RemoteBootstrap.probeScript("dsh web"))
        println("    probe 输出: ${probe.trim().ifEmpty { "(空)" }}")

        println("== [3] 端口转发到远端 3080")
        val localPort = ssh.localForward(3080)
        println("    ✅ 本地 127.0.0.1:$localPort → 远端 127.0.0.1:3080")

        println("== 全流程 ✅ 免密 SSH 链路可用")
    } finally {
        ssh.close()
    }
}
