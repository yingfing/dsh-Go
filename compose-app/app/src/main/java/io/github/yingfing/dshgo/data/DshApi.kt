package io.github.yingfing.dshgo.data

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** 会话摘要（session/list 的行）。 */
data class SessionSummary(
    val sessionId: String,
    val updatedAtMs: Long,
    val running: Boolean,
    val blank: Boolean,
    val cwd: String?,
    val origin: String?,
    val title: String?,
)

/** 聊天里展示的一条事件（简化视图）。 */
data class ChatEntry(
    val seq: Int,
    val type: String,
    val role: String,      // user / assistant / tool
    val text: String,      // 提取后的可见文本
    val timeMs: Long,
    val meta: String = "", // tool 名称等补充
)

/**
 * DshClient 的 Kotlin 精简版：sessions、prompt、cancel、follow（实时事件流）。
 */
class DshApi(
    private val connection: DshConnection,
    private val mux: DshMux,
    private val scope: CoroutineScope,
) {
    fun sessions(): List<SessionSummary> {
        val value = connection.rpc("session/list", JSONObject().put("_request", JSONObject()))
        // value 可能是 {sessions:[...]}；防御性兼容裸数组键
        val arr = value.optJSONArray("sessions")
            ?: value.optJSONArray("items")
            ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val projections = o.optJSONObject("projections")?.optJSONObject("values")
            SessionSummary(
                sessionId = o.optString("sessionId"),
                updatedAtMs = o.optLong("updatedAt", 0L),
                running = o.optBoolean("running"),
                blank = o.optBoolean("blank"),
                cwd = o.optString("cwd").ifBlank { null },
                origin = o.optString("origin").ifBlank { null },
                title = projections?.optString("title")?.ifBlank { null },
            )
        }.filter { it.origin != "subagent" }
            .sortedByDescending { it.updatedAtMs }
    }

    fun createSession(): String {
        val value = connection.rpc("session/create", JSONObject().put("request", JSONObject()))
        return value.optString("sessionId")
    }

    fun rename(sessionId: String, title: String) {
        connection.rpc("session/rename", JSONObject()
            .put("request", JSONObject().put("sessionId", sessionId).put("title", title)))
    }

    fun cancel(sessionId: String) {
        connection.rpc("session/cancel", JSONObject()
            .put("request", JSONObject().put("sessionId", sessionId)))
    }

    /** 发一条消息；返回 requestId（幂等重试用）。 */
    fun prompt(sessionId: String, text: String, mode: String = "queue"): String {
        val id = UUID.randomUUID().toString()
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", text))
        connection.rpc("session/prompt", JSONObject().put(
            "request", JSONObject()
                .put("requestId", id)
                .put("sessionId", sessionId)
                .put("mode", mode)
                .put("content", content)
                .put("clientTimeZone", java.util.TimeZone.getDefault().id)
        ))
        return id
    }

    private fun addressOf(sessionId: String) = JSONObject()
        .put("kind", "session").put("sessionId", sessionId)

    /** 历史翻页：session/page，取 (beforeSeq, throughSeq] 之间更早的事件。 */
    fun historyPage(
        sessionId: String,
        throughSeq: Int,
        beforeSeq: Int,
        maxMessages: Int = 500,
    ): Pair<List<ChatEntry>, Boolean> {
        val value = connection.rpc("session/page", JSONObject().put(
            "request", JSONObject()
                .put("address", addressOf(sessionId))
                .put("throughSeq", throughSeq)
                .put("beforeSeq", beforeSeq)
                .put("maxMessages", maxMessages)
        ))
        val records = value.optJSONArray("records") ?: org.json.JSONArray()
        val entries = (0 until records.length()).mapNotNull { i ->
            records.optJSONObject(i)?.optJSONObject("event")?.let { entryOf(it) }
        }
        return entries to (value.optBoolean("hasMore"))
    }

    /**
     * follow 一条会话：先到 snapshot（records 是历史事件），之后实时 item。
     * 帧类型：`snapshot` / `event`（持久事件） / `assistant-stream`（流式增量）。
     * `activate` 让主机把本会话推给这条流（实测不带 activate 收不到实时事件）。
     * 返回取消句柄。
     */
    fun follow(
        sessionId: String,
        maxMessages: Int = 500,
        onEntry: (ChatEntry) -> Unit,
        onReset: () -> Unit,
        onError: (String) -> Unit,
    ): () -> Unit {
        val streamId = mux.open(
            "session/follow",
            JSONObject().put("request", JSONObject()
                .put("address", addressOf(sessionId))
                .put("activate", true)
                .put("assistantStream", true)
                .put("maxMessages", maxMessages)),
        ) { frame ->
            when (frame) {
                is DshMux.Frame.Item -> {
                    val value = frame.value
                    when (value.optString("type")) {
                        "snapshot" -> {
                            onReset()
                            recordsOf(value).forEach(onEntry)
                        }
                        "event" -> {
                            val event = value.optJSONObject("event") ?: return@open
                            entryOf(event)?.let(onEntry)
                        }
                        "assistant-stream" -> { /* 流式增量：MVP 忽略，等持久 assistant/message */ }
                    }
                }
                is DshMux.Frame.Error -> onError("${frame.code}: ${frame.message}")
                is DshMux.Frame.End -> {}
            }
        }
        return { mux.cancel(streamId) }
    }

    /** 订阅 ready：断线重连后 UI 可以选择重新 follow。 */
    fun onReady(): Flow<Unit> = callbackFlow {
        val job = scope.launch { mux.ready.collect { trySend(Unit) } }
        awaitClose { job.cancel() }
    }

    // ---- 审批（$events waterfall） --------------------------------------

    data class ApprovalRequestUi(
        val eventId: String,
        val sessionId: String,
        val toolName: String,
        val callId: String?,
        val reason: String?,
        val displayReason: String?,
    )

    /** 订阅审批请求（waterfall `approval/request`）。 */
    fun approvals(): Flow<ApprovalRequestUi> = kotlinx.coroutines.flow.callbackFlow {
        val job = scope.launch {
            mux.hostEvents.collect { f ->
                if (f.optString("type") == "waterfall" && f.optString("event") == "approval/request") {
                    val req = f.optJSONObject("request") ?: JSONObject()
                    val display = req.optJSONObject("displayReason")
                    trySend(ApprovalRequestUi(
                        eventId = f.optString("eventId"),
                        sessionId = f.optString("agentId"),
                        toolName = req.optString("toolName", "tool"),
                        callId = req.optString("callId").ifBlank { null },
                        reason = req.optString("reason").ifBlank { null },
                        displayReason = display?.optString("en")?.ifBlank { null },
                    ))
                }
            }
        }
        awaitClose { job.cancel() }
    }

    /** 被取消的审批 eventId（waterfall cancel 帧）。 */
    fun approvalCancellations(): Flow<String> = kotlinx.coroutines.flow.callbackFlow {
        val job = scope.launch {
            mux.hostEvents.collect { f ->
                if (f.optString("type") == "cancel") trySend(f.optString("eventId"))
            }
        }
        awaitClose { job.cancel() }
    }

    /** 回答审批：allowed-once / rejected / next（让其他客户端决定）。 */
    fun respondApproval(eventId: String, decision: String) {
        val outcome = if (decision == "next") JSONObject().put("kind", "next")
        else JSONObject().put("kind", "result").put("value", decision)
        connection.rpc("\$events/result", JSONObject()
            .put("clientId", mux.clientId())
            .put("eventId", eventId)
            .put("outcome", outcome))
    }

    private fun recordsOf(snapshot: JSONObject): List<ChatEntry> {
        val records = snapshot.optJSONArray("records") ?: JSONArray()
        return (0 until records.length()).mapNotNull { i ->
            records.optJSONObject(i)?.optJSONObject("event")?.let { entryOf(it) }
        }
    }

    /** SessionWireEvent → ChatEntry（展示用简化）。 */
    private fun entryOf(event: JSONObject): ChatEntry? {
        val type = event.optString("type")
        val data = event.optJSONObject("data") ?: JSONObject()
        fun msgText(m: JSONObject?): String {
            if (m == null) return ""
            val content = m.optJSONArray("content") ?: return ""
            return (0 until content.length()).mapNotNull { i ->
                val p = content.optJSONObject(i) ?: return@mapNotNull null
                if (p.optString("type") == "text") p.optString("text") else null
            }.joinToString("")
        }
        return when (type) {
            "user/message" -> ChatEntry(
                event.optInt("seq", -1), type, "user",
                msgText(data.optJSONObject("message") ?: data), event.optLong("time", 0L))
            "assistant/message" -> {
                val text = msgText(data.optJSONObject("message"))
                if (text.isBlank()) null else ChatEntry(
                    event.optInt("seq", -1), type, "assistant", text, event.optLong("time", 0L))
            }
            "tool/call" -> ChatEntry(
                event.optInt("seq", -1), type, "tool",
                data.optString("arguments").take(600), event.optLong("time", 0L),
                meta = data.optString("name"))
            "tool/result" -> ChatEntry(
                event.optInt("seq", -1), type, "tool",
                msgText(data.optJSONObject("message")).take(600), event.optLong("time", 0L),
                meta = "result")
            "llm/retry" -> ChatEntry(
                event.optInt("seq", -1), type, "system",
                "LLM 重试 ${data.optInt("retry", 0)}/${data.optInt("maxRetries", 0)}",
                event.optLong("time", 0L))
            "todo/write" -> {
                val todos = data.optJSONArray("todos") ?: JSONArray()
                val text = (0 until todos.length()).joinToString("\n") { i ->
                    val t = todos.optJSONObject(i) ?: return@joinToString ""
                    "${if (t.optBoolean("done")) "☑" else "☐"} ${t.optString("content")}"
                }
                if (text.isBlank()) null else ChatEntry(
                    event.optInt("seq", -1), type, "system", text, event.optLong("time", 0L), meta = "todo")
            }
            "turn/end" -> if (data.optString("reason") == "aborted")
                ChatEntry(event.optInt("seq", -1), type, "system", "（已中断）", event.optLong("time", 0L))
            else null
            else -> null
        }
    }
}
