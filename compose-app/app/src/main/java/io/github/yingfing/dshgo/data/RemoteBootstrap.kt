package io.github.yingfing.dshgo.data

/**
 * 远程 bootstrap（逐段移植 Dart 端 remote_bootstrap.dart）：
 * 状态目录 `$HOME/.dsh-app-remote`（web.pid / web.log / web.cmd / web.st）。
 * 复用存活实例，否则启动 `<launchCommand> --host 127.0.0.1 --port 0 --no-open`，
 * 从日志里抓 `http://127.0.0.1:<port>?token=...` 拿端口与 token。
 *
 * ⚠️ 执行方式照抄原项目 remote_shell.dart：**统一 `sh -lc '<script>'`**（登录 shell，
 * Windows 装了 Git for Windows 也有 sh）。没有 PowerShell 分支——原项目就没有，
 * 自创分支真机踩了引号/编码坑。远端无 sh 时按 noShell 报清晰错误。
 */
object RemoteBootstrap {

    const val DEFAULT_LAUNCH_COMMAND = "dsh web"
    private const val TAG = "DSHAPP"
    private const val STATE_DIR = "\$HOME/.dsh-app-remote"

    data class Endpoint(val port: Int, val token: String, val reused: Boolean, val pid: Int?)

    // ---- 原项目 loginShell()：`sh -lc '<escaped>'` ----------------------------

    /**
     * `sh -lc '<script>'`：bash/zsh/fish/busybox 账号都能跑（原项目注释原话）。
     * 与 POSIX sh 不同，fish 会解释 \\ 和 \'——因此把引号和反斜杠都放到引号外，
     * 保证账号 shell 原样把脚本传给 sh。
     */
    fun loginShell(script: String): String {
        // 原项目 Dart: script.replaceAllMapped(r"['\\]", (m) => "'\\${m[0]}'")
        // 即每个 ' → '\''，每个 \ → '\\'（关引号 + 转义字符 + 重开引号）
        val escaped = Regex("['\\\\]").replace(script) { m -> "'\\" + m.value + "'" }
        return "sh -lc '$escaped'"
    }

    /** 原项目 _missingShell：stderr 里 sh 缺失的特征。 */
    private val missingShellRegex = Regex(
        "'sh' is not recognized|sh: (command )?not found|command not found: sh|No such file or directory.*\\bsh\\b",
        RegexOption.IGNORE_CASE,
    )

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
        b.append("    printf 'DSHAPP exited\\n'; tail -n 20 \"${'$'}D/web.log\" 2>/dev/null | sed '/^$/d; s/^/DSHAPP log /'; exit 1\n")
        b.append("  fi\n")
        b.append("  sleep 1; i=${'$'}((i+1))\n")
        // 每 3 秒把远端日志尾部实时回传（界面进度显示用；空行过滤掉，tagged() 只认 DSHAPP 前缀）
        b.append("  if ${'$'}((i % 3)) -eq 0; then tail -n 5 \"${'$'}D/web.log\" 2>/dev/null | sed '/^$/d; s/^/DSHAPP log /'; fi\n")
        b.append("done\n")
        b.append("printf 'DSHAPP timeout\\n'; tail -n 20 \"${'$'}D/web.log\" 2>/dev/null | sed '/^$/d; s/^/DSHAPP log /'; exit 1\n")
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

    /** 原项目 _missingShell：远端 sh 缺失（stderr 特征匹配）。 */
    private fun missingShell(result: SshTransport.ExecResult): Boolean =
        !result.stdout.contains("$TAG ") && missingShellRegex.containsMatchIn(result.stderr)

    private fun noShellError(result: SshTransport.ExecResult): BootstrapException =
        BootstrapException(
            "远端没有可用的 POSIX sh（Windows 主机请安装 Git for Windows，或在 Linux/macOS 上使用）；" +
                "也可以改用「HTTP 直连」。" +
                result.stderr.trim().take(120).let { if (it.isBlank()) "" else "（远端报错：$it）" },
        )

    /** 探测：存活且命令一致则直接复用。 */
    fun probe(ssh: SshTransport, launchCommand: String): Endpoint? {
        val result = ssh.execResult(loginShell(probeScript(launchCommand)), timeoutSeconds = 25)
        if (missingShell(result)) throw noShellError(result)
        val out = result.stdout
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

    /** 启动并等待日志出现 launch url。错误分类照原项目 parseStart（nodsh/exited/timeout）。 */
    fun start(
        ssh: SshTransport,
        launchCommand: String,
        forceRestart: Boolean = false,
        startTimeoutSeconds: Int = 180,
        onLine: ((String) -> Unit)? = null,
    ): Endpoint {
        val result = ssh.execResult(
            loginShell(startScript(launchCommand, forceRestart, startTimeoutSeconds)),
            timeoutSeconds = startTimeoutSeconds + 50,
            onLine = onLine,
        )
        if (missingShell(result)) throw noShellError(result)
        return parseStart(result.stdout, launchCommand)
    }

    /** 原项目 parseStart 的 Kotlin 版：解析 url 或抛分类明确的错误。 */
    private fun parseStart(stdout: String, launchCommand: String): Endpoint {
        var pid: Int? = null
        var url: String? = null
        var noDsh = false
        var exited = false
        var timedOut = false
        val log = mutableListOf<String>()
        for (t in tagged(stdout)) when (t.key) {
            "started" -> pid = t.value.trim().toIntOrNull()
            "url" -> url = t.value
            "nodsh" -> noDsh = true
            "exited" -> exited = true
            "timeout" -> timedOut = true
            "log" -> log.add(t.value)
        }
        val parsed = url?.let { parseLaunchUrl(it) }
        if (parsed != null) return Endpoint(parsed.first, parsed.second, reused = false, pid = pid)

        // 原项目：token 值脱敏后取非空日志行
        val tail = log.map { it.replace(Regex("token=[^\\s&#]+", RegexOption.IGNORE_CASE), "token=•••") }
            .filter { it.isNotBlank() }.joinToString("\n").trim().take(400)
        val custom = launchCommand != DEFAULT_LAUNCH_COMMAND
        if (noDsh || (exited && Regex(
                "command not found|not found|No such file or directory|can.t open|ENOENT",
                RegexOption.IGNORE_CASE).containsMatchIn(tail))
        ) {
            throw BootstrapException(
                (if (custom) "找不到启动命令 `$launchCommand`" else "远端没有 dsh，先安装：npm install -g @deepseek-ai/dsh") +
                    (if (tail.isBlank()) "" else "\n日志：\n$tail"),
            )
        }
        if (timedOut) throw BootstrapException(
            "启动超时（等待期间日志没有出现 token URL）" + (if (tail.isBlank()) "，且日志为空——检查启动命令是否正确" else "\n日志：\n$tail"),
        )
        if (exited) throw BootstrapException("启动的进程退出了" + (if (tail.isBlank()) "" else "\n日志：\n$tail"))
        throw BootstrapException("远程启动失败：未解析到 launch URL\n${stdout.take(300)}")
    }

    /** 探测 + 按需启动（与原项目一致：统一 `sh -lc`，无平台分支）。onLine 实时回调远端输出行。 */
    fun ensureRunning(
        ssh: SshTransport,
        launchCommand: String,
        startTimeoutSeconds: Int = 180,
        onLine: ((String) -> Unit)? = null,
    ): Endpoint =
        probe(ssh, launchCommand)
            ?: start(ssh, launchCommand, startTimeoutSeconds = startTimeoutSeconds, onLine = onLine)
}
