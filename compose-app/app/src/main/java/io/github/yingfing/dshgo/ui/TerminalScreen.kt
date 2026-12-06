package io.github.yingfing.dshgo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.yingfing.dshgo.data.TerminalApi
import io.github.yingfing.dshgo.data.TerminalFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private val ANSI = Regex("\u001B\\[[0-9;?]*[A-Za-z]|\u001B\\][^\u0007]*\u0007|\r")

/** 会话终端页：attach 实时流 + 输入。 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(
    sessionId: String,
    onBack: () -> Unit,
    vm: TerminalViewModel = viewModel(key = "term-$sessionId", factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = TerminalViewModel(sessionId) as T
    }),
) {
    val screen by vm.screen.collectAsState()
    val error by vm.error.collectAsState()
    val scroll = rememberScrollState()
    var input by remember { mutableStateOf("") }

    // 自动滚到底
    androidx.compose.runtime.LaunchedEffect(screen.length) { scroll.scrollTo(scroll.maxValue) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("终端", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            Column(
                Modifier.weight(1f).fillMaxWidth()
                    .background(Color(0xFF0C0C0E))
                    .verticalScroll(scroll)
                    .padding(12.dp),
            ) {
                Text(
                    screen.ifBlank { "（等待终端输出…）" },
                    color = Color(0xFFD8DEE9),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Row(
                Modifier.fillMaxWidth().imePadding().padding(12.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("输入命令…") },
                    singleLine = false,
                )
                IconButton(onClick = {
                    if (input.isNotBlank()) { vm.write(input + "\n"); input = "" }
                }) {
                    Icon(Icons.AutoMirrored.Filled.Send, "执行",
                        tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

class TerminalViewModel(private val sessionId: String) : ViewModel() {
    val screen = MutableStateFlow("")
    val error = MutableStateFlow<String?>(null)

    private val api = EnginePool.engine.value?.let {
        TerminalApi(it.connection, it.mux)
    }
    private var streamId: String? = null

    init {
        val api = api
        if (api == null) {
            error.value = "未连接主机"
        } else {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val existing = runCatching { api.list(sessionId) }.getOrDefault(emptyList())
                    val id = existing.firstOrNull()?.id ?: api.create(sessionId).id
                    attach(api, id)
                } catch (e: Exception) {
                    error.value = "终端创建失败：${e.message ?: e.javaClass.simpleName}"
                }
            }
        }
    }

    private fun attach(api: TerminalApi, id: String) {
        var buf = ""
        streamId = api.attach(
            sessionId, id,
            onError = { error.value = "终端流错误：$it" },
            onFrame = { f ->
                when (f) {
                    is TerminalFrame.Snapshot -> {
                        buf = strip(f.screen)
                        screen.value = buf
                    }
                    is TerminalFrame.Output -> {
                        buf += strip(f.data)
                        // 只保留最近 64KB，避免无限增长
                        if (buf.length > 65536) buf = buf.substring(buf.length - 65536)
                        screen.value = buf
                    }
                    is TerminalFrame.Status -> {}
                    is TerminalFrame.Ack -> f.refusal?.let { error.value = "输入被拒绝：$it" }
                }
            },
        )
        // snapshot 没有回调参数区分 reset；这里统一靠 snapshot 覆盖
    }

    private fun strip(s: String) = s.replace(ANSI, "")

    fun write(data: String) {
        val api = api ?: return
        val sid = streamId ?: return
        viewModelScope.launch(Dispatchers.IO) { api.write(sid, data) }
    }

    override fun onCleared() {
        streamId?.let { api?.detach(it) }
        super.onCleared()
    }
}
