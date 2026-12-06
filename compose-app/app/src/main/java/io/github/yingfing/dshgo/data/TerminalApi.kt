package io.github.yingfing.dshgo.data

import org.json.JSONObject
import java.util.UUID

/** 一条已创建的终端。 */
data class TerminalInfo(
    val id: String,
    val title: String,
    val cols: Int,
    val rows: Int,
    val running: Boolean,
)

/** 终端帧（attach 流下行的简化视图）。 */
sealed class TerminalFrame {
    data class Snapshot(val sequence: Int, val screen: String, val writable: Boolean) : TerminalFrame()
    data class Output(val sequence: Int, val data: String) : TerminalFrame()
    data class Status(val writable: Boolean) : TerminalFrame()
    data class Ack(val sequence: Int, val refusal: String?) : TerminalFrame()
}

/**
 * 终端 API（对应 Dart 端 TerminalApi 精简版）：
 *  - unary：terminal/list、terminal/create、terminal/close
 *  - attach：mux 双工流，下行 snapshot/output/state/ack，
 *    上行 {type:'write'|'resize', sequence:n,...}（每条连接从 1 起编号）
 */
class TerminalApi(
    private val connection: DshConnection,
    private val mux: DshMux,
) {
    fun list(sessionId: String): List<TerminalInfo> {
        val arr = connection.rpc("terminal/list", JSONObject().put("sessionId", sessionId))
            .optJSONArray("terminals") ?: org.json.JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { infoOf(it) }
        }
    }

    fun create(sessionId: String, cols: Int = 100, rows: Int = 32): TerminalInfo {
        val id = UUID.randomUUID().toString()
        val value = connection.rpc("terminal/create", JSONObject()
            .put("agentId", sessionId)
            .put("request", JSONObject().put("id", id).put("cols", cols).put("rows", rows)))
        return infoOf(value).copy(id = value.optString("id", id))
    }

    fun close(sessionId: String, id: String) {
        connection.rpc("terminal/close", JSONObject()
            .put("agentId", sessionId).put("id", id))
    }

    /**
     * attach 一条终端。返回 (streamId, 帧回调句柄)。
     * onFrame 在 OkHttp 线程触发。
     */
    fun attach(
        sessionId: String,
        id: String,
        onFrame: (TerminalFrame) -> Unit,
        onError: (String) -> Unit,
    ): String = mux.open("terminal/attach", JSONObject()
        .put("agentId", sessionId).put("id", id)) { frame ->
        when (frame) {
            is DshMux.Frame.Item -> parseFrame(frame.value)?.let(onFrame)
            is DshMux.Frame.Error -> onError("${frame.code}: ${frame.message}")
            is DshMux.Frame.End -> {}
        }
    }

    /** 写入输入（自动分块、自增序号；调用方按序调用）。 */
    private var seq = 0
    fun write(streamId: String, data: String) {
        seq += 1
        mux.sendItem(streamId, JSONObject()
            .put("type", "write").put("sequence", seq).put("data", data))
    }

    fun resize(streamId: String, cols: Int, rows: Int) {
        seq += 1
        mux.sendItem(streamId, JSONObject()
            .put("type", "resize").put("sequence", seq).put("cols", cols).put("rows", rows))
    }

    fun detach(streamId: String) = mux.cancel(streamId)

    private fun infoOf(o: JSONObject) = TerminalInfo(
        id = o.optString("id"),
        title = o.optString("title").ifBlank { "terminal" },
        cols = o.optInt("cols", 100),
        rows = o.optInt("rows", 32),
        running = o.optBoolean("running", true),
    )

    private fun parseFrame(v: JSONObject): TerminalFrame? = when (v.optString("type")) {
        "snapshot" -> TerminalFrame.Snapshot(
            v.optInt("sequence", 0), v.optString("screen"), v.optBoolean("writable"))
        "output" -> TerminalFrame.Output(v.optInt("sequence", 0), v.optString("data"))
        "state" -> TerminalFrame.Status(v.optBoolean("writable"))
        "ack" -> TerminalFrame.Ack(v.optInt("sequence", 0), v.optString("refusal").ifBlank { null })
        else -> null
    }
}
