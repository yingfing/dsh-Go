package io.github.yingfing.dshgo.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** 主机列表本地持久化（SharedPreferences + JSON）。cookie 不落盘，登录态每次重连。 */
@Serializable
data class StoredHost(
    val id: String,
    val name: String,
    val baseUrl: String,
    val launchToken: String = "",
    val pastedCookie: String = "",
    /** "direct"（HTTP 直连）或 "ssh"（SSH 隧道 + 自动拉起） */
    val kind: String = "direct",
    val sshHost: String = "",
    val sshPort: Int = 22,
    val sshUser: String = "",
    val sshPassword: String = "",
    val sshPrivateKeyPem: String = "",
    /** Trust-on-first-use 固定的主机指纹 */
    val sshFingerprint: String = "",
    /** 远端拉起命令，默认 `dsh web` */
    val launchCommand: String = RemoteBootstrap.DEFAULT_LAUNCH_COMMAND,
    /** 远端启动等待秒数（npx 首跑下载包慢，可调大），默认 180 */
    val startTimeoutSeconds: Int = 180,
) {
    val isSsh: Boolean get() = kind == "ssh"
}

class HostStore(context: Context) {
    private val prefs = context.getSharedPreferences("dsh_hosts", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): List<StoredHost> {
        val raw = prefs.getString("hosts", null) ?: return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(StoredHost.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    fun save(hosts: List<StoredHost>) {
        prefs.edit().putString("hosts", json.encodeToString(ListSerializer(StoredHost.serializer()), hosts)).apply()
    }
}
