package io.github.yingfing.dshgo.data

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * 逻辑多路复用（对应 Dart 端 DshMux）：
 *  - 打开连接后先开内置 `$events` 流，首个 item 必须是
 *    `{"type":"ready","clientId":..,"host":{..}}`，之后才算一个 generation
 *  - `open(endpoint, args)` 发 `{"type":"open","streamId":uuid,...}`，
 *    之后 host 回 `{"type":"item"/"end"/"error","streamId":..}`
 *  - follow 流每个连接代都从新 snapshot 开始
 */
class DshMux(private val connection: DshConnection) {

    sealed class Frame {
        data class Item(val value: JSONObject) : Frame()
        data class Error(val code: String, val message: String) : Frame()
        data object End : Frame()
    }

    private val generation = AtomicInteger(0)
    private val clientId = UUID.randomUUID().toString()
    private var socket: WebSocket? = null

    private val _ready = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val ready: SharedFlow<Unit> = _ready

    /** `$events` 流上的主机事件（ready 之后的 waterfall/cancel/emit 原帧）。 */
    private val _hostEvents = MutableSharedFlow<JSONObject>(
        extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val hostEvents: SharedFlow<JSONObject> = _hostEvents

    /** 当前 generation 的 clientId（$events/result 回答要用）。 */
    fun clientId(): String = clientId

    fun isReady(): Boolean = generation.get() > 0

    private val streams = HashMap<String, (Frame) -> Unit>()
    private var eventsId: String = ""
    private var pendingOpen = mutableListOf<Pair<String, Pair<String, JSONObject>>>() // (streamId, endpoint..args)

    /** 连接并等待 ready。 */
    fun connect() {
        socket = connection.openMuxSocket(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                eventsId = UUID.randomUUID().toString()
                send(JSONObject().put("type", "open").put("streamId", eventsId)
                    .put("endpoint", "\$events").put("payload", JSONObject().put("args", JSONObject())))
            }
            override fun onMessage(webSocket: WebSocket, text: String) = onFrame(JSONObject(text))
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: okhttp3.Response?) {
                generation.set(0)
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                generation.set(0)
            }
        })
    }

    /** 阻塞等待 $events ready（握手成功）。超时返回 false——调用方据此快速报错而非干挂。 */
    fun awaitReady(timeoutSeconds: Long = 10): Boolean {
        val start = System.currentTimeMillis()
        while (!isReady() && System.currentTimeMillis() - start < timeoutSeconds * 1000) {
            Thread.sleep(100)
        }
        return isReady()
    }

    private fun send(f: JSONObject): Boolean = socket?.send(f.toString()) ?: false

    private fun onFrame(frame: JSONObject) {
        val streamId = frame.optString("streamId")
        val type = frame.optString("type")
        if (streamId == eventsId) {
            if (type == "item") {
                val value = frame.optJSONObject("value") ?: return
                if (value.optString("type") == "ready") {
                    generation.incrementAndGet()
                    // 重放本代还没发出的 open 帧
                    val pending = pendingOpen.toList(); pendingOpen.clear()
                    pending.forEach { (sid, pair) ->
                        send(JSONObject().put("type", "open").put("streamId", sid)
                            .put("endpoint", pair.first).put("payload", pair.second))
                    }
                    _ready.tryEmit(Unit)
                } else {
                    _hostEvents.tryEmit(value)
                }
            }
            return
        }
        val sink = streams[streamId] ?: return
        when (type) {
            "item" -> sink(Frame.Item(frame.optJSONObject("value") ?: JSONObject(frame.optString("value", "{}"))))
            "error" -> {
                val e = frame.optJSONObject("error") ?: JSONObject()
                sink(Frame.Error(e.optString("code", "unknown"), e.optString("message", "stream error")))
            }
            "end" -> sink(Frame.End)
        }
    }

    /**
     * 打开一条逻辑流（如 `session/follow`）。回调在 OkHttp 线程上触发，
     * 使用方自行切主线程。返回 streamId 以便 cancel。
     * 与 Dart 客户端一致：args 会被包进 `{"args": ...}`（$events 用空 args）。
     */
    fun open(endpoint: String, args: JSONObject, onFrame: (Frame) -> Unit): String {
        val streamId = UUID.randomUUID().toString()
        streams[streamId] = onFrame
        val payload = JSONObject().put("args", args)
        if (generation.get() > 0) {
            send(JSONObject().put("type", "open").put("streamId", streamId)
                .put("endpoint", endpoint).put("payload", payload))
        } else {
            pendingOpen.add(streamId to (endpoint to payload))
        }
        return streamId
    }

    fun cancel(streamId: String) {
        streams.remove(streamId)
        send(JSONObject().put("type", "cancel").put("streamId", streamId))
    }

    /** 上行一个 item（如终端 write/resize 命令）。 */
    fun sendItem(streamId: String, value: JSONObject) {
        send(JSONObject().put("type", "item").put("streamId", streamId).put("value", value))
    }

    fun close() {
        socket?.close(1000, "bye")
        socket = null
        streams.clear()
    }
}
