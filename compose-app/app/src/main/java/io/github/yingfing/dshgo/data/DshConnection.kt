package io.github.yingfing.dshgo.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit

/** 一个可连接的远程主机（`dsh web`）。 */
data class DshHost(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    /** e.g. `http://192.168.1.10:3080` */
    val baseUrl: String,
    /** 登录方式一：粘贴 `dsh web: http://...?token=...` 的 launch token */
    val launchToken: String = "",
    /** 登录方式二：直接粘贴浏览器里复制的完整 cookie（`dsh-auth-...=v1....`） */
    val pastedCookie: String = "",
    /** 覆盖 `Host` 头（SSH 隧道场景：`127.0.0.1:<远端端口>`，绕过 Host 围栏）。 */
    val hostHeader: String = "",
)

/** 已登录的会话凭据：cookie 绑定 authority（host:port），30 天有效。 */
data class DshCredentials(
    val cookieName: String,
    val cookieValue: String,
    val authority: String,
) {
    fun header() = "$cookieName=$cookieValue"
}

class DshAuthException(message: String) : Exception(message)
class DshRpcException(val code: String, message: String) : Exception(message)

/**
 * DSH 引擎 HTTP 客户端（对应 Dart 端 DshHttpCarrier）：
 *  - 登录：`GET {base}/?token=<launch token>` → 响应 Set-Cookie 签发会话 cookie
 *  - RPC：`POST /api/<namespace>/<method>`，信封
 *    `{"type":"client-request","rpcId":..,"method":..,"payload":{"args":..}}`
 *    响应 `{"type":"server-response","rpcId":..,"result":{"ok":true,"value":..}}`
 *  - 所有请求带 `Host: <authority>` 头（cookie 与 authority 绑定），绝不带 Origin。
 */
class DshConnection(
    private val host: DshHost,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    var credentials: DshCredentials? = null
        private set

    private fun authority(): String {
        if (host.hostHeader.isNotBlank()) return host.hostHeader
        val url = host.baseUrl.trimEnd('/').toHttpUrlOrNull()
            ?: throw DshAuthException("无效的地址: ${host.baseUrl}")
        val port = if (url.port != 80 && url.port != 443) url.port else url.scheme.let { if (it == "https") 443 else 80 }
        return "${url.host}:$port"
    }

    /** Cookie 名规则：`dsh-auth-<base64url(sha256(authority))>` */
    fun cookieNameFor(authority: String = authority()): String =
        "dsh-auth-" + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(authority.toByteArray()))

    /** launch-token 登录。成功返回凭据；HTTP 非 200 或无 cookie 抛 DshAuthException。 */
    fun login(): DshCredentials {
        val base = host.baseUrl.trimEnd('/')
        val authority = authority()
        // 登录请求禁止跟随重定向：Set-Cookie 签发在 303 响应上，
        // 跟随后的最终响应没有 cookie（会导致误报 401）。
        val noRedirect = http.newBuilder().followRedirects(false).build()
        if (host.pastedCookie.isNotBlank()) {
            // 直接使用粘贴的 cookie（形如 name=value 或完整 cookie 串）作为凭据，
            // 并发探活请求验证有效性（服务器不会再为它签发 Set-Cookie）。
            val pair = host.pastedCookie.trim().trim('"')
            val name = pair.substringBefore('=').trim()
            val value = pair.substringAfter('=', missingDelimiterValue = "").trim()
            if (name.isBlank() || value.isBlank()) throw DshAuthException("粘贴的 cookie 格式无效")
            credentials = DshCredentials(name, value, authority)
            val probe = Request.Builder().url("$base/").header("Host", authority)
                .header("Cookie", credentials!!.header()).build()
            noRedirect.newCall(probe).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403)
                    throw DshAuthException("粘贴的 cookie 已失效（HTTP ${resp.code}）")
            }
            return credentials!!
        }
        if (host.launchToken.isBlank()) throw DshAuthException("缺少 launch token 或 cookie")
        val req = Request.Builder().url("$base/?token=${host.launchToken.trim()}").header("Host", authority).build()
        noRedirect.newCall(req).execute().use { resp ->
            if (!(resp.isSuccessful || resp.code in 300..399))
                throw DshAuthException("登录失败：HTTP ${resp.code}")
            val cookies = resp.headers("Set-Cookie")
            val target = cookies.firstOrNull { it.startsWith(cookieNameFor(authority) + "=") }
                ?: throw DshAuthException("响应中没有会话 cookie（token 可能过期）")
            val value = target.substringBefore(';').substringAfter('=')
            val name = target.substringBefore(';').substringBefore('=')
            credentials = DshCredentials(name, value, authority)
        }
        return credentials!!
    }

    private fun requestBuilder(path: String): Request.Builder {
        val c = credentials ?: throw DshAuthException("未登录")
        val base = host.baseUrl.trimEnd('/')
        return Request.Builder()
            .url("$base$path")
            .header("Host", c.authority)
            .header("Cookie", c.header())
    }

    /**
     * Unary RPC。业务失败（result.ok=false）抛 DshRpcException；
     * 载体拒绝（401/403/404/415）抛 DshAuthException/IllegalStateException。
     */
    fun rpc(method: String, args: JSONObject): JSONObject {
        val bodyJson = buildJsonObject {
            put("type", "client-request")
            put("rpcId", UUID.randomUUID().toString())
            put("method", method)
            put("payload", JsonObject(mapOf("args" to Json.parseToJsonElement(args.toString()))))
        }
        val req = requestBuilder("/api/$method")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaTypeOrNull()))
            .build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string() ?: ""
            if (resp.code != 200) throw IllegalStateException("HTTP ${resp.code} from $method: ${text.take(200)}")
            val root = JSONObject(text)
            if (root.optString("type") != "server-response")
                throw IllegalStateException("$method: invalid server-response envelope")
            val result = root.optJSONObject("result")
                ?: throw IllegalStateException("$method: server-response without result")
            if (result.optBoolean("ok")) {
                return result.optJSONObject("value") ?: JSONObject()
            }
            val err = result.optJSONObject("error") ?: JSONObject()
            throw DshRpcException(err.optString("code", "unknown"), err.optString("message", "rpc failed"))
        }
    }

    /** 打开 `/api/remote.mux` WebSocket（已带 Host + Cookie）。 */
    fun openMuxSocket(listener: okhttp3.WebSocketListener): okhttp3.WebSocket {
        val base = host.baseUrl.trimEnd('/').replaceFirst("http", "ws")
        val req = requestBuilder("/api/remote.mux")
            .url("$base/api/remote.mux")
            .build()
        return http.newWebSocket(req, listener)
    }

    fun close() {
        http.dispatcher.executorService.shutdown()
        http.connectionPool.evictAll()
    }
}
