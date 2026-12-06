package io.github.yingfing.dshgo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.yingfing.dshgo.data.ChatEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 聊天页（follow 实时流 + prompt/cancel）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    sessionId: String,
    onBack: () -> Unit,
    onOpenTerminal: () -> Unit = {},
    vm: ChatViewModel = viewModel(key = sessionId, factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ChatViewModel(sessionId) as T
    }),
) {
    val entries by vm.entries.collectAsState()
    val running by vm.running.collectAsState()
    val error by vm.error.collectAsState()
    val approval by vm.pendingApproval.collectAsState()
    val hasMore by vm.hasMore.collectAsState()
    val loadingOlder by vm.loadingOlder.collectAsState()
    val listState = rememberLazyListState()

    // 新消息到达时滚到底
    LaunchedEffect(entries.size) {
        if (entries.isNotEmpty()) listState.animateScrollToItem(entries.size - 1)
    }

    // 审批弹窗
    approval?.let { req ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { vm.dismissApproval(req) },
            title = { Text("需要审批：${req.toolName}") },
            text = {
                Column {
                    req.displayReason?.let { Text(it) }
                    req.reason?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { vm.respond(req, "allowed-once") }) {
                    Text("允许一次")
                }
            },
            dismissButton = {
                Row {
                    androidx.compose.material3.TextButton(onClick = { vm.respond(req, "rejected") }) {
                        Text("拒绝")
                    }
                    androidx.compose.material3.TextButton(onClick = { vm.respond(req, "next") }) {
                        Text("跳过")
                    }
                }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(sessionId.take(18), style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                },
                actions = {
                    IconButton(onClick = onOpenTerminal) {
                        Icon(Icons.Filled.Terminal, "终端")
                    }
                    if (running) IconButton(onClick = { vm.cancel() }) {
                        Icon(Icons.Filled.Stop, "停止", tint = MaterialTheme.colorScheme.error)
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "loadOlder") {
                    if (hasMore) {
                        androidx.compose.material3.TextButton(
                            onClick = { vm.loadOlder() },
                            enabled = !loadingOlder,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (loadingOlder) "加载中…" else "加载更早的消息")
                        }
                    }
                }
                items(entries, key = { "${it.seq}-${it.timeMs}-${it.type}" }) { e -> EntryCard(e) }
            }
            PromptBar(
                enabled = true,
                running = running,
                onSend = { vm.prompt(it) },
                onCancel = { vm.cancel() },
            )
        }
    }
}

@Composable
private fun EntryCard(e: ChatEntry) {
    val scheme = MaterialTheme.colorScheme
    val alignEnd = e.role == "user"
    Card(
        Modifier.fillMaxWidth(),
        colors = when (e.role) {
            "user" -> androidx.compose.material3.CardDefaults.cardColors(
                containerColor = scheme.primaryContainer)
            "assistant" -> androidx.compose.material3.CardDefaults.cardColors(
                containerColor = scheme.surfaceVariant)
            else -> androidx.compose.material3.CardDefaults.cardColors(
                containerColor = scheme.surface.copy(alpha = 0.6f))
        },
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (e.role) {
                        "user" -> "你"
                        "assistant" -> "DeepSeek"
                        "tool" -> "工具 · ${e.meta}"
                        else -> e.meta.ifBlank { "系统" }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (e.role == "user") {
                Text(e.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            } else {
                MarkdownText(e.text, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
    if (alignEnd) Box(Modifier.fillMaxWidth()) {}
}

@Composable
private fun PromptBar(enabled: Boolean, running: Boolean, onSend: (String) -> Unit, onCancel: () -> Unit) {
    var text by remember { mutableStateOf("") }
    Row(
        Modifier.fillMaxWidth().imePadding().padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.weight(1f),
            placeholder = { Text(if (running) "任务运行中（可追加指令）" else "说点什么…") },
            enabled = enabled,
        )
        IconButton(
            onClick = { if (running) onCancel() else { if (text.isNotBlank()) { onSend(text); text = "" } } },
        ) {
            Icon(
                if (running) Icons.Filled.Stop else Icons.AutoMirrored.Filled.Send,
                contentDescription = if (running) "停止" else "发送",
                tint = if (running) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        }
    }
}

class ChatViewModel(private val sessionId: String) : ViewModel() {
    val entries = MutableStateFlow<List<ChatEntry>>(emptyList())
    val running = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    val pendingApproval = MutableStateFlow<io.github.yingfing.dshgo.data.DshApi.ApprovalRequestUi?>(null)
    val hasMore = MutableStateFlow(false)
    val loadingOlder = MutableStateFlow(false)

    private var unfollow: (() -> Unit)? = null
    private var promptJob: Job? = null

    init {
        startFollow()
        startApprovals()
    }

    private fun startApprovals() {
        val api = EnginePool.engine.value?.api ?: return
        viewModelScope.launch(Dispatchers.IO) {
            launch {
                api.approvals().collect { req ->
                    if (req.sessionId == sessionId) pendingApproval.value = req
                }
            }
            launch {
                api.approvalCancellations().collect { eventId ->
                    if (pendingApproval.value?.eventId == eventId) pendingApproval.value = null
                }
            }
        }
    }

    fun dismissApproval(req: io.github.yingfing.dshgo.data.DshApi.ApprovalRequestUi) {
        if (pendingApproval.value == req) pendingApproval.value = null
        respond(req, "next")  // 不决定就放行给其他客户端
    }

    fun respond(req: io.github.yingfing.dshgo.data.DshApi.ApprovalRequestUi, decision: String) {
        val api = EnginePool.engine.value?.api ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try { api.respondApproval(req.eventId, decision) } catch (_: Exception) { }
            if (pendingApproval.value == req) pendingApproval.value = null
        }
    }

    private fun startFollow() {
        val api = EnginePool.engine.value?.api ?: run {
            error.value = "未连接主机"
            return
        }
        val scope = viewModelScope
        promptJob = scope.launch(Dispatchers.IO) {
            // 主机断线重连后重新 follow
            launch {
                api.onReady().collect {
                    unfollow?.invoke()
                    follow(api)
                }
            }
            follow(api)
            // 轮询 session/list 来点亮"运行中"徽标（MVP：不做完整事件推断）
            while (true) {
                kotlinx.coroutines.delay(4000)
                try {
                    val s = api.sessions().firstOrNull { it.sessionId == sessionId }
                    running.value = s?.running ?: false
                } catch (_: Exception) { }
            }
        }
    }

    private fun follow(api: io.github.yingfing.dshgo.data.DshApi) {
        unfollow = api.follow(
            sessionId,
            onReset = {
                entries.value = emptyList()
                hasMore.value = true  // snapshot 只带最近 500 条，顶部可再翻
            },
            onError = { e -> error.value = "实时流错误：$e" },
            onEntry = { e ->
                // MutableStateFlow 线程安全，OkHttp 回调线程直接写入
                val cur = entries.value.toMutableList()
                cur.removeAll { it.seq == e.seq }
                cur.add(e)
                cur.sortBy { it.seq }
                entries.value = cur
            },
        )
    }

    /** 往回翻更早的历史（session/page）。 */
    fun loadOlder() {
        val api = EnginePool.engine.value?.api ?: return
        val cur = entries.value
        if (cur.isEmpty() || loadingOlder.value) return
        val oldest = cur.minOf { it.seq }
        val newest = cur.maxOf { it.seq }
        loadingOlder.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val (older, more) = api.historyPage(sessionId, newest, oldest)
                val known = cur.map { it.seq }.toSet()
                val merged = (older.filter { it.seq !in known } + cur).sortedBy { it.seq }
                entries.value = merged
                hasMore.value = more && older.isNotEmpty()
            } catch (e: Exception) {
                error.value = "加载历史失败：${e.message ?: e.javaClass.simpleName}"
            }
            loadingOlder.value = false
        }
    }

    fun prompt(text: String) {
        val api = EnginePool.engine.value?.api ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                api.prompt(sessionId, text, mode = if (running.value) "steer" else "queue")
                error.value = null
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { error.value = "发送失败：${e.message ?: e.javaClass.simpleName}" }
            }
        }
    }

    fun cancel() {
        val api = EnginePool.engine.value?.api ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try { api.cancel(sessionId) } catch (_: Exception) { }
        }
    }

    override fun onCleared() {
        unfollow?.invoke()
        promptJob?.cancel()
        super.onCleared()
    }
}
