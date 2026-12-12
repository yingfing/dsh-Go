package io.github.yingfing.dshgo.data

/**
 * 远程 bootstrap（逐段移植 Dart 端 remote_bootstrap.dart）：
 * 状态目录 `$HOME/.dsh-app-remote`（web.pid / web.log / web.cmd / web.st）。
 * 复用存活实例，否则启动 `<launchCommand> --host 127.0.0.1 --port 0 --no-open`，
 * 从日志里抓 `http://127.0.0.1:<port>?token=...` 拿端口与 token。
 */
object RemoteBootstrap {

    const val DEFAULT_LAUNCH_COMMAND = "dsh web"
    private const val TAG = "DSHAPP"
    private const val STATE_DIR = "\$HOME/.dsh-app-remote"

    data class Endpoint(val port: Int, val token: String, val reused: Boolean, val pid: Int?)

    // ---- 脚本（POSIX sh） ----------------------------------------------------

    /** 启动命令默认 `dsh web`；非默认命令跳过 PATH 探测（由用户保证可用）。 */
    private fun dshSearch(): String = """
if ! command -v dsh >/dev/null 2>&1; then
  F=""
  for c in "${'$'}HOME/.local/bin" "${'$'}HOME/.npm-global/bin" "${'$'}HOME/.npm/bin" "${'$'}HOME/.volta/bin" "${'$'}HOME/.bun/bin" \
           "${'$'}HOME/.local/share/pnpm" "${'$'}HOME/Library/pnpm" /usr/local/bin /opt/homebrew/bin \
           "${'$'}HOME"/.nvm/versions/node/*/bin "${'$'}HOME"/.local/share/fnm/node-versions/*/installation/bin; do
    if [ -x "${'$'}c/dsh" ]; then F="${'$'}c"; fi
  done
  if [ -n "${'$'}F" ]; then PATH="${'$'}F:${'$'}PATH"; export PATH; fi
fi
if ! command -v dsh >/dev/null 2>&1; then printf 'DSHAPP nodsh\n'; exit 127; fi
printf 'DSHAPP dsh %s\n' "${'$'}(command -v dsh)"
""".trim() + "\n"

    private fun prelude(): String = """
umask 077
D="$STATE_DIR"
_st() {
  if [ -r "/proc/${'$'}1/stat" ]; then
    S=${'$'}(cat "/proc/${'$'}1/stat" 2>/dev/null) || return 1
    S=${'$'}{S##*) }
    set -- ${'$'}S
    [ "${'$'}#" -ge 20 ] || return 1
    shift 19
    printf '%s\n' "${'$'}1"
  else
    ps -p "${'$'}1" -o lstart= 2>/dev/null
  fi
}
ours() {
  kill -0 "${'$'}1" 2>/dev/null || return 1
  if [ -f "${'$'}D/web.st" ]; then
    A=${'$'}(_st "${'$'}1") || return 1
    B=${'$'}(cat "${'$'}D/web.st" 2>/dev/null) || return 1
    [ -n "${'$'}A" ] && [ -n "${'$'}B" ] && [ "${'$'}A" = "${'$'}B" ]
    return ${'$'}?
  fi
  A=${'$'}(ps -p "${'$'}1" -o args= 2>/dev/null) || return 1
  case "${'$'}A" in
    *'--host 127.0.0.1 --port 0 --no-open'*) return 0;;
    *) return 1;;
  esac
}
""".trim() + "\n"

    private fun stopOld(): String = """
if [ -f "${'$'}D/web.pid" ]; then
  P=${'$'}(cat "${'$'}D/web.pid" 2>/dev/null)
  if [ -n "${'$'}P" ] && ours "${'$'}P"; then
    if command -v pkill >/dev/null 2>&1; then pkill -TERM -P "${'$'}P" 2>/dev/null; fi
    kill "${'$'}P" 2>/dev/null
    i=0; while kill -0 "${'$'}P" 2>/dev/null && [ ${'$'}i -lt 10 ]; do sleep 1; i=${'$'}((i+1)); done
    ours "${'$'}P" && kill -9 "${'$'}P" 2>/dev/null
  fi
  rm -f "${'$'}D/web.pid"
fi
""".trim() + "\n"

    fun probeScript(launchCommand: String): String = prelude() + """
printf 'DSHAPP home %s\n' "${'$'}HOME"
if [ -f "${'$'}D/web.pid" ]; then
  P=${'$'}(cat "${'$'}D/web.pid" 2>/dev/null)
  if [ -n "${'$'}P" ] && ours "${'$'}P"; then
    printf 'DSHAPP alive %s\n' "${'$'}P"
    if [ "${'$'}(cat "${'$'}D/web.cmd" 2>/dev/null)" = '${launchCommand.replace("'", "'\\''")}' ]; then printf 'DSHAPP samecmd\n'; fi
    L=${'$'}(grep -E 'https?://[^ ]*[?&]token=' "${'$'}D/web.log" 2>/dev/null | tail -n 1)
    printf 'DSHAPP url %s\n' "${'$'}L"
  else
    rm -f "${'$'}D/web.pid"
  fi
fi
true
""".trim() + "\n"

    fun startScript(launchCommand: String, forceRestart: Boolean, startTimeoutSeconds: Int = 60): String {
        val seconds = startTimeoutSeconds.coerceIn(5, 600)
        val cmd = launchCommand.replace("'", "'\\''")
        val b = StringBuilder(prelude())
        b.append("printf 'DSHAPP home %s\\n' \"${'$'}HOME\"\n")
        b.append("mkdir -p \"${'$'}D\" || { printf 'DSHAPP nodir\\n'; exit 70; }\n")
        b.append("chmod 700 \"${'$'}D\" 2>/dev/null\n")
        if (forceRestart) {
            b.append(stopOld())
        } else {
            b.append("""
if [ -f "${'$'}D/web.pid" ]; then
  P=${'$'}(cat "${'$'}D/web.pid" 2>/dev/null)
  if [ -n "${'$'}P" ] && ours "${'$'}P"; then printf 'DSHAPP shared\n'; exit 73; fi
fi
""")
        }
        if (launchCommand == DEFAULT_LAUNCH_COMMAND) b.append(dshSearch())
        b.append("printf '%s' '$cmd' > \"${'$'}D/web.cmd\"\n")
        b.append(": > \"${'$'}D/web.log\"\n")
        b.append("NO_COLOR=1; export NO_COLOR\n")
        b.append("N=\"\"; if command -v nohup >/dev/null 2>&1; then N=nohup; fi\n")
        b.append("${'$'}N $cmd --host 127.0.0.1 --port 0 --no-open </dev/null >>\"${'$'}D/web.log\" 2>&1 &\n")
        b.append("P=${'$'}!\n")
        b.append("_st \"${'$'}P\" > \"${'$'}D/web.st\"\n")
        b.append("printf '%s\\n' \"${'$'}P\" > \"${'$'}D/web.pid\"\n")
        b.append("printf 'DSHAPP started %s\\n' \"${'$'}P\"\n")
        b.append("i=0\n")
        b.append("while [ ${'$'}i -lt $seconds ]; do\n")
        b.append("  L=${'$'}(grep -E 'https?://[^ ]*[?&]token=' \"${'$'}D/web.log\" 2>/dev/null | tail -n 1)\n")
        b.append("  if [ -n \"${'$'}L\" ]; then printf 'DSHAPP url %s\\n' \"${'$'}L\"; exit 0; fi\n")
        b.append("  if ! kill -0 \"${'$'}P\" 2>/dev/null; then\n")
        b.append("    printf 'DSHAPP exited\\n'; tail -n 20 \"${'$'}D/web.log\" 2>/dev/null | sed 's/^/DSHAPP log /'; exit 1\n")
        b.append("  fi\n")
        b.append("  sleep 1; i=${'$'}((i+1))\n")
        // 每 3 秒把远端日志尾部实时回传（界面进度显示用；tagged() 只认 DSHAPP 前缀，无副作用）
        b.append("  if ${'$'}((i % 3)) -eq 0; then tail -n 5 \"${'$'}D/web.log\" 2>/dev/null | sed 's/^/DSHAPP log /'; fi\n")
        b.append("done\n")
        b.append("printf 'DSHAPP timeout\\n'; tail -n 20 \"${'$'}D/web.log\" 2>/dev/null | sed 's/^/DSHAPP log /'; exit 1\n")
        return b.toString()
    }

    // ---- 输出解析 ------------------------------------------------------------

    private data class Tagged(val key: String, val value: String)

    private fun tagged(stdout: String): List<Tagged> = stdout.split('\n').mapNotNull { raw ->
        val line = raw.trimEnd()
        if (!line.startsWith("$TAG ")) return@mapNotNull null
        val rest = line.substring(TAG.length + 1)
        val space = rest.indexOf(' ')
        if (space < 0) Tagged(rest, "") else Tagged(rest.substring(0, space), rest.substring(space + 1))
    }

    /** 从日志行解析 `http://127.0.0.1:<port>?token=...`。 */
    fun parseLaunchUrl(line: String): Pair<Int, String>? {
        val m = Regex("https?://[^ ]*[?&]token=([^ &]+)").find(line.trim()) ?: return null
        val url = m.value
        val port = Regex("127\\.0\\.0\\.1:(\\d+)").find(url)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return port to m.groupValues[1]
    }

    class BootstrapException(message: String) : SshException(message)

    /** 探测：存活且命令一致则直接复用。 */
    fun probe(ssh: SshTransport, launchCommand: String): Endpoint? {
        val out = ssh.exec(probeScript(launchCommand), timeoutSeconds = 25)
        var pid: Int? = null
        var same = false
        var url: String? = null
        for (t in tagged(out)) when (t.key) {
            "alive" -> pid = t.value.trim().toIntOrNull()
            "samecmd" -> same = true
            "url" -> url = t.value
        }
        if (pid != null && same && url != null) {
            val (port, token) = parseLaunchUrl(url) ?: return null
            return Endpoint(port, token, reused = true, pid = pid)
        }
        return null
    }

    /** 启动并等待日志出现 launch url。 */
    fun start(
        ssh: SshTransport,
        launchCommand: String,
        forceRestart: Boolean = false,
        startTimeoutSeconds: Int = 180,
        onLine: ((String) -> Unit)? = null,
    ): Endpoint {
        val out = ssh.exec(
            startScript(launchCommand, forceRestart, startTimeoutSeconds),
            timeoutSeconds = startTimeoutSeconds + 50,
            onLine = onLine,
        )
        var pid: Int? = null
        var url: String? = null
        for (t in tagged(out)) when (t.key) {
            "started" -> pid = t.value.trim().toIntOrNull()
            "url" -> url = t.value
        }
        val parsed = url?.let { parseLaunchUrl(it) }
            ?: throw BootstrapException(
                "远程启动失败：${tagged(out).filter { it.key == "log" || it.key == "exited" || it.key == "timeout" || it.key == "nodsh" }
                    .joinToString(" | ") { "${it.key} ${it.value}" }.ifBlank { out.take(300) }}",
            )
        return Endpoint(parsed.first, parsed.second, reused = false, pid = pid)
    }

    /** 探测远端 shell 类型：Windows OpenSSH 默认 shell 是 cmd（`echo %OS%` 输出 Windows_NT）。 */
    fun isWindows(ssh: SshTransport): Boolean {
        val out = runCatching { ssh.exec("echo %OS%", timeoutSeconds = 10) }.getOrDefault("")
        return out.contains("Windows_NT")
    }

    /**
     * Windows 启动脚本（PowerShell 单行，分号分隔；避免双引号——整段包在 powershell -Command "..." 里）。
     * 逻辑：目录准备 → 已有日志含 token 且端口存活则复用 → 否则 Start-Process 后台启动 → 轮询日志拿 URL。
     */
    fun windowsStartScript(launchCommand: String, startTimeoutSeconds: Int): String {
        val seconds = startTimeoutSeconds.coerceIn(5, 600)
        val cmd = launchCommand.replace("'", "''") // PowerShell 单引号转义
        return listOf(
            "\$ErrorActionPreference='SilentlyContinue'",
            "\$D=Join-Path \$env:USERPROFILE '.dsh-app-remote'",
            "New-Item -ItemType Directory -Force \$D | Out-Null",
            "Set-Location \$D",
            "Write-Output ('DSHAPP home ' + \$env:USERPROFILE)",
            "\$pat='https?://127\\.0\\.0\\.1:\\d+/[^ ]*token=[^ &]+'",
            "function TryUrl{ \$m=Select-String -Path .\\web.log -Pattern \$pat | Select-Object -Last 1; if(\$m){\$m.Matches[0].Value}else{\$null} }",
            "\$u=TryUrl",
            "if(\$u){",
            "  \$port=[int]([regex]::Match(\$u,'127\\.0\\.0\\.1:(\\d+)').Groups[1].Value)",
            "  \$c=New-Object Net.Sockets.TcpClient",
            "  \$ok=try{\$c.Connect('127.0.0.1',\$port);\$true}catch{\$false}; \$c.Close()",
            "  if(\$ok){ Write-Output ('DSHAPP url ' + \$u); exit 0 }",
            "}",
            "'' | Set-Content .\\web.log",
            "Start-Process -WindowStyle Hidden cmd -ArgumentList ('/c cd /d \"' + \$D + '\" && $cmd --host 127.0.0.1 --port 0 --no-open > web.log 2>&1')",
            "for(\$i=0; \$i -lt $seconds; \$i++){",
            "  \$u=TryUrl",
            "  if(\$u){ Write-Output ('DSHAPP url ' + \$u); exit 0 }",
            "  if(\$i % 3 -eq 0){ Get-Content .\\web.log -Tail 5 -ErrorAction SilentlyContinue | ForEach-Object { Write-Output ('DSHAPP log ' + \$_) } }",
            "  Start-Sleep 1",
            "}",
            "Write-Output 'DSHAPP timeout'",
            "Get-Content .\\web.log -Tail 20 | ForEach-Object { Write-Output ('DSHAPP log ' + \$_) }",
        ).joinToString("; ")
    }

    /** Windows 探测+按需启动（复用条件：日志有 token 且对应端口可连通）。onLine 实时回调每行输出。 */
    fun ensureRunningWindows(
        ssh: SshTransport,
        launchCommand: String,
        startTimeoutSeconds: Int = 180,
        onLine: ((String) -> Unit)? = null,
    ): Endpoint {
        val script = windowsStartScript(launchCommand, startTimeoutSeconds)
        val out = ssh.exec(
            "powershell -NoProfile -Command \"$script\"",
            timeoutSeconds = startTimeoutSeconds + 40,
            onLine = onLine,
        )
        var url: String? = null
        for (t in tagged(out)) when (t.key) {
            "url" -> url = t.value
        }
        val parsed = url?.let { parseLaunchUrl(it) }
            ?: throw BootstrapException(
                "远程启动失败：${tagged(out).filter { it.key == "log" || it.key == "timeout" || it.key == "home" }
                    .joinToString(" | ") { "${it.key} ${it.value}" }.ifBlank { out.take(300) }}",
            )
        return Endpoint(parsed.first, parsed.second, reused = false, pid = null)
    }

    /** 探测 + 按需启动（Windows 自动走 PowerShell 分支）。onLine 实时回调远端输出行。 */
    fun ensureRunning(
        ssh: SshTransport,
        launchCommand: String,
        startTimeoutSeconds: Int = 180,
        onLine: ((String) -> Unit)? = null,
    ): Endpoint =
        if (isWindows(ssh)) ensureRunningWindows(ssh, launchCommand, startTimeoutSeconds, onLine)
        else probe(ssh, launchCommand)
            ?: start(ssh, launchCommand, startTimeoutSeconds = startTimeoutSeconds, onLine = onLine)
}
