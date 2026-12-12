package probe

import io.github.yingfing.dshgo.data.RemoteBootstrap

/** 输出 Windows 启动脚本（PowerShell），供沙箱 pwsh 做语法解析验证。 */
fun main(args: Array<String>) {
    val cmd = args.getOrNull(0) ?: "npx @deepseek-ai/dsh web"
    print(RemoteBootstrap.windowsStartScript(cmd, 180))
}
