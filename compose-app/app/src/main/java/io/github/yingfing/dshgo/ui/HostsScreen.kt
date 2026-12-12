package io.github.yingfing.dshgo.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
        val ssh: io.github.yingfing.dshgo.data.SshTransport? = null,
    ) {
        fun close() {
            mux.close()
            connection.close()
            ssh?.close()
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
    val logs by vm.logs.collectAsState()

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
        Column(
            Modifier.padding(padding).fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Text(
                engine?.let { "已连接：${it.host.name}" } ?: "未连接",
                style = MaterialTheme.typography.bodyMedium,
                color = if (engine != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            if (engine != null) {
                Button(onClick = { vm.disconnect() }, enabled = !busy) { Text("断开") }
            }
            status?.let {
                Text(it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp))
            }
            // 连接/测试过程的实时日志小窗（最新 8 行，等宽字体）
            if (busy && logs.isNotEmpty()) {
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        logs.takeLast(8).forEach { line ->
                            Text(
                                "› ${line.take(160)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 1.dp),
                                maxLines = 2,
                            )
                        }
                    }
                }
            }
            AddHostCard(
                expanded = adding,
                busy = busy,
                onSubmit = { h -> vm.addAndConnect(h) },
                onTest = { h -> vm.testHost(h) },
                onExpand = { vm.startAdd() },
                onCancel = { vm.cancelAdd() },
            )
            hosts.forEach { h ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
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
                            Text(if (h.isSsh) "SSH ${h.sshUser}@${h.sshHost}:${h.sshPort}" else h.baseUrl,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Button(onClick = { vm.connect(h) }, enabled = !busy) { Text("连接") }
                        IconButton(onClick = { vm.delete(h) }, enabled = !busy) {
                            Icon(Icons.Filled.Delete, contentDescription = "删除",
                                tint = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddHostCard(
    expanded: Boolean,
    busy: Boolean,
    onSubmit: (io.github.yingfing.dshgo.data.StoredHost) -> Unit,
    onTest: (io.github.yingfing.dshgo.data.StoredHost) -> Unit,
    onExpand: () -> Unit,
    onCancel: () -> Unit,
) {
    // 卡片常驻组合，remember 的草稿在收起后保留，下次展开不用重新填写
    var sshMode by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var cookie by remember { mutableStateOf("") }
    var sshHost by remember { mutableStateOf("") }
    var sshPort by remember { mutableStateOf("22") }
    var sshUser by remember { mutableStateOf("root") }
    var sshPassword by remember { mutableStateOf("") }
    var launchCommand by remember { mutableStateOf(io.github.yingfing.dshgo.data.RemoteBootstrap.DEFAULT_LAUNCH_COMMAND) }
    var startTimeout by remember { mutableStateOf("180") }
    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable(enabled = !busy) { if (expanded) onCancel() else onExpand() },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Add, contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("添加主机", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                Text(if (expanded) "收起 ▲" else "点击添加 ▼",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (expanded) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                FilterChip(selected = !sshMode, onClick = { sshMode = false }, label = { Text("HTTP 直连") })
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = sshMode, onClick = { sshMode = true }, label = { Text("SSH 自动拉起") })
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(name, { name = it }, label = { Text("名称") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            if (sshMode) {
                OutlinedTextField(sshHost, { sshHost = it }, label = { Text("SSH 地址（192.168.1.10）") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                Spacer(Modifier.height(8.dp))
                Row {
                    OutlinedTextField(sshPort, { sshPort = it }, label = { Text("端口") },
                        modifier = Modifier.width(100.dp), singleLine = true)
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(sshUser, { sshUser = it }, label = { Text("用户名") },
                        modifier = Modifier.weight(1f), singleLine = true)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(sshPassword, { sshPassword = it }, label = { Text("SSH 密码（或留空用密钥）") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(launchCommand, { launchCommand = it },
                    label = { Text("远端启动命令（默认 dsh web）") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(startTimeout, { startTimeout = it },
                    label = { Text("启动等待秒数（默认 180，npx 首跑可调大）") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
            } else {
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
            }
            Spacer(Modifier.height(12.dp))
            Row {
                Button(
                    onClick = {
                        val id = java.util.UUID.randomUUID().toString()
                        onSubmit(
                            if (sshMode) io.github.yingfing.dshgo.data.StoredHost(
                                id = id, name = name, baseUrl = "", kind = "ssh",
                                sshHost = sshHost.trim(), sshPort = sshPort.trim().toIntOrNull() ?: 22,
                                sshUser = sshUser.trim(), sshPassword = sshPassword,
                                launchCommand = launchCommand.trim().ifBlank {
                                    io.github.yingfing.dshgo.data.RemoteBootstrap.DEFAULT_LAUNCH_COMMAND
                                },
                                startTimeoutSeconds = startTimeout.trim().toIntOrNull()?.coerceIn(5, 600) ?: 180,
                            ) else io.github.yingfing.dshgo.data.StoredHost(
                                id = id, name = name, baseUrl = url.trim(), kind = "direct",
                                launchToken = token, pastedCookie = cookie,
                            )
                        )
                    },
                    enabled = !busy && name.isNotBlank() &&
                        (if (sshMode) sshHost.isNotBlank() else url.isNotBlank()),
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Text("连接并保存")
                }
                Spacer(Modifier.width(12.dp))
                OutlinedButton(
                    onClick = {
                        val id = java.util.UUID.randomUUID().toString()
                        val h = if (sshMode) io.github.yingfing.dshgo.data.StoredHost(
                            id = id, name = name, baseUrl = "", kind = "ssh",
                            sshHost = sshHost.trim(), sshPort = sshPort.trim().toIntOrNull() ?: 22,
                            sshUser = sshUser.trim(), sshPassword = sshPassword,
                            launchCommand = launchCommand.trim().ifBlank {
                                io.github.yingfing.dshgo.data.RemoteBootstrap.DEFAULT_LAUNCH_COMMAND
                            },
                        ) else io.github.yingfing.dshgo.data.StoredHost(
                            id = id, name = name, baseUrl = url.trim(), kind = "direct",
                            launchToken = token, pastedCookie = cookie,
                        )
                        onTest(h)
                    },
                    enabled = !busy && name.isNotBlank() &&
                        (if (sshMode) sshHost.isNotBlank() else url.isNotBlank()),
                ) { Text("测试") }
                Spacer(Modifier.width(12.dp))
                OutlinedButton(onClick = onCancel, enabled = !busy) { Text("收起") }
            }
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

    /** 连接/测试过程中的实时日志（界面滚动小窗显示，最新在后）。 */
    val logs = MutableStateFlow<List<String>>(emptyList())

    fun pushLog(line: String) {
        logs.value = (logs.value + line).takeLast(100)
    }

    fun startAdd() { adding.value = true }
    fun cancelAdd() { adding.value = false }

    fun delete(h: StoredHost) {
        hosts.value = hosts.value.filterNot { it.id == h.id }
        store.save(hosts.value)
        if (EnginePool.engine.value?.host?.id == h.id) {
            EnginePool.engine.value?.close()
            EnginePool.engine.value = null
        }
    }

    fun connect(h: StoredHost) {
        busy.value = true
        status.value = null
        logs.value = emptyList()
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val old = EnginePool.engine.value
            val engine = try {
                openEngine(h)
            } catch (e: Exception) {
                // 旧连接保留：新连接失败不影响现有会话
                status.value = "连接失败：${e.message ?: e.javaClass.simpleName}"
                busy.value = false
                return@launch
            }
            old?.close()
            EnginePool.engine.value = engine
            adding.value = false
            status.value = "已连接"
            busy.value = false
        }
    }

    fun addAndConnect(h: io.github.yingfing.dshgo.data.StoredHost) {
        val stored = if (!h.isSsh) h.copy(baseUrl = normalizeBaseUrl(h.baseUrl)) else h
        busy.value = true
        status.value = "连接中…"
        logs.value = emptyList()
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val old = EnginePool.engine.value
            val engine = try {
                openEngine(stored)
            } catch (e: Exception) {
                status.value = "连接失败：${e.message ?: e.javaClass.simpleName}"
                // 失败也落库（去重更新）：填了半天表单不该白填，修好网络/参数后可直接「连接」
                saveDedupe(stored)
                applyPendingFingerprint(stored)
                busy.value = false
                return@launch
            }
            old?.close()
            EnginePool.engine.value = engine
            saveDedupe(stored)   // 连上了 → 常驻保存（同地址去重更新）
            applyPendingFingerprint(stored)
            adding.value = false
            status.value = "已连接"
            busy.value = false
        }
    }

    /** 新主机首连的 TOFU 指纹落库。 */
    private fun applyPendingFingerprint(stored: StoredHost) {
        pendingFingerprint?.takeIf { it.first == stored.id }?.let { (_, fp) ->
            hosts.value = hosts.value.map {
                if (sameTarget(it, stored) && it.sshFingerprint.isBlank()) it.copy(sshFingerprint = fp) else it
            }
            store.save(hosts.value)
        }
        pendingFingerprint = null
    }

    /** 轻量 HTTP 探活：任何 HTTP 响应（含 303/4xx）即视为端口活着，不做登录。 */
    private fun httpProbe(url: String, hostHeader: String? = null): Boolean = runCatching {
        val client = okhttp3.OkHttpClient.Builder()
            .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
        val b = okhttp3.Request.Builder().url(url)
        hostHeader?.let { b.header("Host", it) }
        client.newCall(b.build()).execute().use { true }
    }.getOrDefault(false)

    /** 只测连通性，不落库、不建登录态/ mux（比连接快）：SSH 走 认证→拉起→HTTP 探活。 */
    fun testHost(h: io.github.yingfing.dshgo.data.StoredHost) {
        val candidate = if (!h.isSsh) h.copy(baseUrl = normalizeBaseUrl(h.baseUrl)) else h
        busy.value = true
        status.value = "测试中…"
        logs.value = emptyList()
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            var ssh: io.github.yingfing.dshgo.data.SshTransport? = null
            try {
                if (candidate.isSsh) {
                    status.value = "SSH 认证中…"
                    pushLog("SSH 连接 ${candidate.sshHost}:${candidate.sshPort}（用户 ${candidate.sshUser.ifBlank { "免密" }}）")
                    ssh = io.github.yingfing.dshgo.data.SshTransport(
                        sshHost = candidate.sshHost, sshPort = candidate.sshPort, user = candidate.sshUser,
                        password = candidate.sshPassword, privateKeyPem = candidate.sshPrivateKeyPem,
                        pinnedFingerprint = candidate.sshFingerprint.ifBlank { null },
                    )
                    pushLog("✅ 认证通过，指纹 ${ssh.fingerprint.take(16)}…")
                    if (candidate.sshFingerprint.isBlank()) {
                        pinFingerprint(candidate, ssh.fingerprint)
                    }
                    status.value = "探测/拉起 dsh web…"
                    val endpoint = io.github.yingfing.dshgo.data.RemoteBootstrap.ensureRunning(
                        ssh, candidate.launchCommand, candidate.startTimeoutSeconds,
                        onLine = { line ->
                            pushLog(line)
                            if (line.startsWith("DSHAPP log ")) {
                                status.value = "远端：${line.removePrefix("DSHAPP log ").takeLast(120)}"
                            } else if (line.startsWith("DSHAPP url ")) {
                                status.value = "引擎就绪，建立隧道…"
                            } else if (line.startsWith("DSHAPP ")) {
                                status.value = line.take(120)
                            }
                        },
                    )
                    pushLog("隧道转发 127.0.0.1 → 远端 127.0.0.1:${endpoint.port}")
                    val localPort = ssh.localForward(endpoint.port)
                    status.value = "HTTP 探活 127.0.0.1:$localPort…"
                    if (!httpProbe(
                            "http://127.0.0.1:$localPort/?token=${endpoint.token}",
                            hostHeader = "127.0.0.1:${endpoint.port}",
                        )
                    ) throw io.github.yingfing.dshgo.data.SshException("隧道 HTTP 无响应")
                } else {
                    if (!httpProbe("${candidate.baseUrl}/?token=${candidate.launchToken}"))
                        throw io.github.yingfing.dshgo.data.SshException("HTTP 无响应")
                }
                status.value = "✅ 测试通过：${candidate.name} 可连接"
            } catch (e: Exception) {
                status.value = "❌ 测试失败：${e.message ?: e.javaClass.simpleName}"
            } finally {
                runCatching { ssh?.close() }
                busy.value = false
            }
        }
    }

    /** 首连 TOFU 固定指纹：已入库主机按同目标匹配更新并立即落盘；新主机记到待落库指纹。 */
    private fun pinFingerprint(target: StoredHost, fingerprint: String) {
        val exists = hosts.value.any { sameTarget(it, target) }
        if (exists) {
            hosts.value = hosts.value.map {
                if (sameTarget(it, target)) it.copy(sshFingerprint = fingerprint) else it
            }
            store.save(hosts.value)
        } else {
            pendingFingerprint = target.id to fingerprint
        }
    }

    /** 新主机首连成功后的 TOFU 指纹（saveDedupe 落库时补上）。 */
    private var pendingFingerprint: Pair<String, String>? = null

    /** 保存并去重：同一地址（直连同 baseUrl / SSH 同主机+端口+用户）只保留一条，字段以新值为准。 */
    private fun saveDedupe(stored: StoredHost) {
        val exists = hosts.value.any { sameTarget(it, stored) }
        hosts.value = if (exists) {
            hosts.value.map { if (sameTarget(it, stored)) it.copy(
                name = stored.name, baseUrl = stored.baseUrl, launchToken = stored.launchToken,
                pastedCookie = stored.pastedCookie, sshHost = stored.sshHost, sshPort = stored.sshPort,
                sshUser = stored.sshUser, sshPassword = stored.sshPassword,
                launchCommand = stored.launchCommand,
                startTimeoutSeconds = stored.startTimeoutSeconds,
                sshFingerprint = stored.sshFingerprint.ifBlank { it.sshFingerprint },
            ) else it }
        } else hosts.value + stored
        store.save(hosts.value)
    }

    private fun sameTarget(a: StoredHost, b: StoredHost): Boolean =
        if (a.isSsh) b.isSsh && a.sshHost == b.sshHost && a.sshPort == b.sshPort && a.sshUser == b.sshUser
        else !b.isSsh && a.baseUrl == b.baseUrl

    /** 局域网友好：`192.168.1.10:3080` 这类裸地址自动补 `http://`。 */
    private fun normalizeBaseUrl(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return s
        return if (!s.startsWith("http://") && !s.startsWith("https://")) "http://$s" else s
    }

    fun testActive() {
        EnginePool.engine.value?.let { connect(it.host) }
    }

    /** 断开当前主机连接（远端 dsh web 保持运行，下次连接直接复用）。 */
    fun disconnect() {
        EnginePool.engine.value?.close()
        EnginePool.engine.value = null
        status.value = "已断开"
    }

    private fun openEngine(h: StoredHost): EnginePool.Engine {
        var ssh: io.github.yingfing.dshgo.data.SshTransport? = null
        val dshHost: io.github.yingfing.dshgo.data.DshHost = if (h.isSsh) {
            // SSH 模式：连上 → 探测/拉起 dsh web → 本地转发隧道 → 在隧道上登录
            status.value = "SSH 连接中…"
            pushLog("SSH 连接 ${h.sshHost}:${h.sshPort}（用户 ${h.sshUser.ifBlank { "免密" }}）")
            ssh = io.github.yingfing.dshgo.data.SshTransport(
                sshHost = h.sshHost, sshPort = h.sshPort, user = h.sshUser,
                password = h.sshPassword, privateKeyPem = h.sshPrivateKeyPem,
                pinnedFingerprint = h.sshFingerprint.ifBlank { null },
            )
            pushLog("✅ 认证通过，指纹 ${ssh.fingerprint.take(16)}…")
            // 首连固定指纹（按同目标匹配，覆盖已入库主机；新主机由 addAndConnect 落库）
            if (h.sshFingerprint.isBlank()) {
                pinFingerprint(h, ssh.fingerprint)
            }
            status.value = "探测/拉起 dsh web…"
            val endpoint = io.github.yingfing.dshgo.data.RemoteBootstrap.ensureRunning(
                ssh, h.launchCommand, h.startTimeoutSeconds,
                onLine = { line ->
                    pushLog(line)
                    // 实时把远端过程回显到界面（DSHAPP log 去前缀；其余行原样）
                    if (line.startsWith("DSHAPP log ")) {
                        status.value = "远端：${line.removePrefix("DSHAPP log ").takeLast(120)}"
                    } else if (line.startsWith("DSHAPP url ")) {
                        status.value = "引擎就绪，建立隧道…"
                    } else if (line.startsWith("DSHAPP ")) {
                        status.value = line.take(120)
                    }
                },
            )
            pushLog("隧道转发 127.0.0.1 → 远端 127.0.0.1:${endpoint.port}${if (endpoint.reused) "（复用已有实例）" else "（新启动 pid=${endpoint.pid ?: "?"}）"}")
            val localPort = ssh.localForward(endpoint.port)
            status.value = "登录引擎…"
            pushLog("本地端口 127.0.0.1:$localPort，登录中…")
            io.github.yingfing.dshgo.data.DshHost(
                id = h.id, name = h.name,
                baseUrl = "http://127.0.0.1:$localPort",
                launchToken = endpoint.token,
                hostHeader = "127.0.0.1:${endpoint.port}",
            )
        } else {
            status.value = "登录引擎…"
            pushLog("直连 ${h.baseUrl}")
            io.github.yingfing.dshgo.data.DshHost(id = h.id, name = h.name, baseUrl = h.baseUrl,
                launchToken = h.launchToken, pastedCookie = h.pastedCookie)
        }
        try {
            val conn = DshConnection(dshHost)
            conn.login()  // 网络 IO，须在 IO 线程
            pushLog("✅ 登录成功")
            status.value = "建立 WebSocket…"
            val mux = DshMux(conn)
            val api = DshApi(conn, mux, io.github.yingfing.dshgo.AppGraph.appScope)
            mux.connect()
            if (!mux.awaitReady(10)) throw io.github.yingfing.dshgo.data.SshException("WebSocket 握手超时（引擎 10 秒内未响应）")
            pushLog("✅ 握手完成，已连接")
            return EnginePool.Engine(h, conn, mux, api, ssh)
        } catch (e: Exception) {
            pushLog("❌ ${e.message ?: e.javaClass.simpleName}")
            ssh?.close()
            throw e
        }
    }
}
