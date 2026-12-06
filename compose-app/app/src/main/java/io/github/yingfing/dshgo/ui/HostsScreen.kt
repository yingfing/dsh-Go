package io.github.yingfing.dshgo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.yingfing.dshgo.AppGraph
import io.github.yingfing.dshgo.data.DshHost
import io.github.yingfing.dshgo.data.DshApi
import io.github.yingfing.dshgo.data.DshConnection
import io.github.yingfing.dshgo.data.DshMux
import io.github.yingfing.dshgo.data.StoredHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/** 当前连接的引擎（全局）。 */
object EnginePool {
    val engine = MutableStateFlow<Engine?>(null)

    class Engine(
        val host: StoredHost,
        val connection: DshConnection,
        val mux: DshMux,
        val api: DshApi,
    ) {
        fun close() {
            mux.close()
            connection.close()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostsScreen(vm: HostsViewModel = viewModel()) {
    val hosts by vm.hosts.collectAsState()
    val engine by EnginePool.engine.collectAsState()
    val adding by vm.adding.collectAsState()
    val status by vm.status.collectAsState()
    val busy by vm.busy.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("远程主机") },
                actions = {
                    IconButton(onClick = { vm.testActive() }) { Icon(Icons.Filled.Refresh, "重连") }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { vm.startAdd() }) { Icon(Icons.Filled.Add, "添加主机") }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            Text(
                engine?.let { "已连接：${it.host.name}" } ?: "未连接",
                style = MaterialTheme.typography.bodyMedium,
                color = if (engine != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            status?.let {
                Text(it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp))
            }
            if (adding) {
                AddHostCard(
                    busy = busy,
                    onSubmit = { name, url, token, cookie -> vm.addAndConnect(name, url, token, cookie) },
                    onCancel = { vm.cancelAdd() },
                )
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(hosts, key = { it.id }) { h ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (engine?.host?.id == h.id) Icons.Filled.CheckCircle else Icons.Filled.CloudOff,
                                contentDescription = null,
                                tint = if (engine?.host?.id == h.id) MaterialTheme.colorScheme.secondary
                                       else MaterialTheme.colorScheme.outline,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(h.name, style = MaterialTheme.typography.titleMedium)
                                Text(h.baseUrl, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Button(onClick = { vm.connect(h) }, enabled = !busy) { Text("连接") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddHostCard(
    busy: Boolean,
    onSubmit: (String, String, String, String) -> Unit,
    onCancel: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var cookie by remember { mutableStateOf("") }
    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("添加主机", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
            OutlinedTextField(name, { name = it }, label = { Text("名称") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(url, { url = it }, label = { Text("地址（http://192.168.1.10:3080）") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(token, { token = it },
                label = { Text("launch token（dsh web 打印的 ?token=...）") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(cookie, { cookie = it },
                label = { Text("或直接粘贴浏览器 cookie（可选）") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(12.dp))
            Row {
                Button(
                    onClick = { onSubmit(name, url, token, cookie) },
                    enabled = !busy && name.isNotBlank() && url.isNotBlank(),
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Text("连接并保存")
                }
                Spacer(Modifier.width(12.dp))
                OutlinedButton(onClick = onCancel, enabled = !busy) { Text("取消") }
            }
        }
    }
}

class HostsViewModel : ViewModel() {
    private val store = AppGraph.hostStore
    val hosts = MutableStateFlow(store.load())
    val adding = MutableStateFlow(false)
    val busy = MutableStateFlow(false)
    val status = MutableStateFlow<String?>(null)

    fun startAdd() { adding.value = true }
    fun cancelAdd() { adding.value = false }

    fun connect(h: StoredHost) {
        busy.value = true
        status.value = null
        viewModelScope.launch(io.github.yingfing.dshgo.AppGraph.appScope.let { kotlinx.coroutines.Dispatchers.IO }) {
            EnginePool.engine.value?.close()
            val engine = try {
                openEngine(h)
            } catch (e: Exception) {
                status.value = "连接失败：${e.message ?: e.javaClass.simpleName}"
                EnginePool.engine.value = null
                busy.value = false
                return@launch
            }
            EnginePool.engine.value = engine
            adding.value = false
            status.value = "已连接"
            busy.value = false
        }
    }

    fun addAndConnect(name: String, url: String, token: String, cookie: String) {
        val h = StoredHost(id = UUID.randomUUID().toString(), name = name,
            baseUrl = normalizeBaseUrl(url), launchToken = token, pastedCookie = cookie)
        hosts.value = hosts.value + h
        store.save(hosts.value)
        connect(h)
    }

    /** 局域网友好：`192.168.1.10:3080` 这类裸地址自动补 `http://`。 */
    private fun normalizeBaseUrl(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return s
        return if (!s.startsWith("http://") && !s.startsWith("https://")) "http://$s" else s
    }

    fun testActive() {
        EnginePool.engine.value?.let { connect(it.host) }
    }

    private fun openEngine(h: StoredHost): EnginePool.Engine {
        val dshHost = DshHost(id = h.id, name = h.name, baseUrl = h.baseUrl,
            launchToken = h.launchToken, pastedCookie = h.pastedCookie)
        val conn = DshConnection(dshHost)
        conn.login()  // 网络 IO，须在 IO 线程
        val mux = DshMux(conn)
        val api = DshApi(conn, mux, io.github.yingfing.dshgo.AppGraph.appScope)
        mux.connect()
        return EnginePool.Engine(h, conn, mux, api)
    }
}
