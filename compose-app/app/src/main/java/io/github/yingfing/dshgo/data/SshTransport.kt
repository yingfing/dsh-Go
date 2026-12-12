package io.github.yingfing.dshgo.data

import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.direct.Parameters
import net.schmizz.sshj.userauth.keyprovider.PKCS8KeyFile
import java.io.Closeable
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

open class SshException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * SSH 链路（对应 Dart 端 SshHostLink 的传输部分，sshj 实现）：
 *  1. 连接 SSH（密码 / 私钥 / 免密 none 认证）
 *  2. 主机指纹 Trust-on-first-use：首连记录指纹并放行，后续不匹配则拒绝（防中间人）
 *  3. exec 远程脚本（bootstrap 探测/拉起 dsh web）
 *  4. 本地端口转发隧道 → 远端 127.0.0.1:<port>
 */
class SshTransport(
    val sshHost: String,
    val sshPort: Int,
    val user: String,
    password: String = "",
    privateKeyPem: String = "",
    /** 已固定的主机指纹（SHA256 base64）；为空表示首连，连接后取回。 */
    private var pinnedFingerprint: String? = null,
) : Closeable {

    var fingerprint: String = pinnedFingerprint ?: ""
        private set

    private val client = SSHClient()

    companion object {
        /** Android 自带的精简版 BC 没有 X25519 等算法；用完整版 BouncyCastle 替换。幂等。 */
        @Volatile private var providerInstalled = false
        fun ensureCryptoProvider() {
            if (providerInstalled) return
            synchronized(this) {
                if (providerInstalled) return
                val bc = org.bouncycastle.jce.provider.BouncyCastleProvider()
                java.security.Security.removeProvider(bc.name)
                java.security.Security.insertProviderAt(bc, 1)
                providerInstalled = true
            }
        }
    }

    init {
        ensureCryptoProvider()
        // 连接/读超时：默认 0 = 无限等待，主机不可达时会永久卡死
        client.connectTimeout = 15000
        client.timeout = 30000
        // 指纹校验自己做（TOFU），这里放行底层校验
        client.addHostKeyVerifier(object : net.schmizz.sshj.transport.verification.HostKeyVerifier {
            override fun verify(hostname: String?, port: Int, key: java.security.PublicKey?): Boolean {
                val encoded = key?.encoded ?: return false
                val fp = MessageDigest.getInstance("SHA-256").digest(encoded)
                    .let { java.util.Base64.getEncoder().withoutPadding().encodeToString(it) }
                fingerprint = fp
                return pinnedFingerprint?.let { pinned -> fp == pinned } ?: true
            }
            override fun findExistingAlgorithms(hostname: String?, port: Int): List<String> = emptyList()
        })
        client.connect(sshHost, sshPort)
        if (password.isNotBlank()) {
            client.authPassword(user, password)
        } else if (privateKeyPem.isNotBlank()) {
            val kf = PKCS8KeyFile()
            kf.init(java.io.StringReader(privateKeyPem))
            client.authPublickey(user, kf)
        } else {
            // 免密场景（无密码、无私钥，如 PermitEmptyPasswords 或嵌入式设备）：
            // 1) 先发协议层 "none" 认证请求，服务器允许空凭据时直接通过；
            // 2) 不行再退一步试空密码 password 认证（接受任意密码的服务器也能过）。
            try {
                client.auth(user, net.schmizz.sshj.userauth.method.AuthNone())
            } catch (e: net.schmizz.sshj.userauth.UserAuthException) {
                try {
                    client.authPassword(user, "")
                } catch (e2: Exception) {
                    throw SshException(
                        "服务器不接受免密登录（none / 空密码均被拒绝），请填写 SSH 密码或私钥",
                        e2,
                    )
                }
            }
        }
        if (!client.isAuthenticated) throw SshException("SSH 认证失败")
        if (pinnedFingerprint != null && fingerprint != pinnedFingerprint) {
            throw SshException("主机指纹变化（可能是中间人攻击或主机重装），请删除主机后重新添加")
        }
    }

    /** 一次远程执行的结果（对应原项目 RemoteExecResult）。 */
    data class ExecResult(val stdout: String, val stderr: String)

    /** 执行远程脚本，返回完整结果；onLine 在读到每行输出时实时回调（用于界面进度）。 */
    fun exec(script: String, timeoutSeconds: Int = 100, onLine: ((String) -> Unit)? = null): String =
        execResult(script, timeoutSeconds, onLine).stdout

    fun execResult(script: String, timeoutSeconds: Int = 100, onLine: ((String) -> Unit)? = null): ExecResult {
        val session = client.startSession()
        // 看门狗：远端静默（不输出也不退出）时强制关 session 产生 EOF，避免读循环永久阻塞
        val watchdog = Thread {
            try { Thread.sleep(timeoutSeconds * 1000L) } catch (_: InterruptedException) { return@Thread }
            runCatching { session.close() }
        }.apply { isDaemon = true }
        watchdog.start()
        try {
            val cmd = session.exec(script)
            val sb = StringBuilder()
            val errSb = StringBuilder()
            // stderr 必须并发读：串行先读 stdout 再读 stderr 时，
            // stderr 管道缓冲区（~64KB）填满会反过来阻塞远端写 stdout → 死锁
            Thread {
                runCatching {
                    cmd.errorStream.bufferedReader().forEachLine { errSb.appendLine(it) }
                }
            }.apply { isDaemon = true }.start()
            cmd.inputStream.bufferedReader().forEachLine { line ->
                sb.appendLine(line)
                onLine?.invoke(line)
            }
            cmd.join(5, TimeUnit.SECONDS)
            return ExecResult(sb.toString(), errSb.toString())
        } finally {
            runCatching { watchdog.interrupt() }
            session.close()
        }
    }

    private val forwardServers = java.util.concurrent.CopyOnWriteArrayList<ServerSocket>()

    /**
     * 打开本地端口转发隧道到远端 127.0.0.1:[remotePort]。
     * 返回本地监听端口（baseUrl 用 http://127.0.0.1:<localPort>）。
     * ⚠️ sshj 的 LocalPortForwarder.listen() 在当前线程阻塞 accept，必须放后台线程，
     * 否则调用方协程被永久卡死（真机踩过：状态停在 DSHAPP url 后转圈不止）。
     */
    fun localForward(remotePort: Int): Int {
        val server = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        val forwarder = client.newLocalPortForwarder(
            Parameters("127.0.0.1", server.localPort, "127.0.0.1", remotePort), server,
        )
        forwardServers.add(server)
        Thread { runCatching { forwarder.listen() } }.apply { isDaemon = true }.start()
        return server.localPort
    }

    override fun close() {
        // 先关监听 socket（accept 抛异常退出转发线程），再断开 SSH
        runCatching { forwardServers.forEach { it.close() } }
        forwardServers.clear()
        runCatching { client.disconnect() }
    }
}
