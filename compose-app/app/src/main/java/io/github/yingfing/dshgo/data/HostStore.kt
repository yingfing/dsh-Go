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
)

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
