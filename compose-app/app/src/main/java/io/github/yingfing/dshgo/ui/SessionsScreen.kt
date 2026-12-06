package io.github.yingfing.dshgo.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.yingfing.dshgo.data.SessionSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(vm: SessionsViewModel = viewModel(), onOpenChat: (String) -> Unit = {}) {
    val sessions by vm.sessions.collectAsState()
    val loading by vm.loading.collectAsState()
    val error by vm.error.collectAsState()
    val engine by EnginePool.engine.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("会话") },
                actions = {
                    IconButton(onClick = { vm.refresh() }) { Icon(Icons.Filled.Refresh, "刷新") }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { vm.newSession { onOpenChat(it) } }) {
                Icon(Icons.Filled.Add, "新会话")
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (engine == null) {
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("还没有连接主机", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.padding(4.dp))
                    Text("到「主机」页添加一个运行着 dsh web 的引擎", style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                Column {
                    error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            if (loading) Text(
                                "加载中…", style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                        }
                        items(sessions, key = { it.sessionId }) { s ->
                            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                                .clickable { onOpenChat(s.sessionId) }) {
                                Column(Modifier.padding(14.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            s.title ?: s.sessionId.take(18),
                                            style = MaterialTheme.typography.titleSmall,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (s.running) Badge { Text("运行中") }
                                    }
                                    Row {
                                        Text(
                                            s.cwd ?: "—",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                                                .format(Date(s.updatedAtMs)),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

class SessionsViewModel : ViewModel() {
    val sessions = MutableStateFlow<List<SessionSummary>>(emptyList())
    val loading = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)

    fun refresh() {
        val api = EnginePool.engine.value?.api ?: run {
            error.value = "未连接主机"
            return
        }
        loading.value = true
        error.value = null
        viewModelScope.launch(Dispatchers.IO) {
            try {
                sessions.value = api.sessions()
            } catch (e: Exception) {
                error.value = "加载失败：${e.message ?: e.javaClass.simpleName}"
            }
            loading.value = false
        }
    }

    fun newSession(open: (String) -> Unit) {
        val api = EnginePool.engine.value?.api ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val id = api.createSession()
                kotlinx.coroutines.withContext(Dispatchers.Main) { open(id) }
            } catch (e: Exception) {
                error.value = "创建失败：${e.message ?: e.javaClass.simpleName}"
            }
        }
    }
}
