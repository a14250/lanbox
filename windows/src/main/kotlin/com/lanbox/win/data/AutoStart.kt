package com.lanbox.win.data

/**
 * 开机自启：写 HKCU 的 Run 键（当前用户，不需要管理员权限）。
 * 只有 jpackage 打包后的 exe 才拿得到自身路径，源码直跑模式返回 null（不做自启）。
 */
object AutoStart {

    private const val RUN_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private const val VALUE = "LanBoxFileBox"

    /** jpackage 启动器注入的属性，指向 exe 自身 */
    private fun exePath(): String? = System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() }

    val supported: Boolean get() = exePath() != null

    fun isEnabled(): Boolean {
        if (!supported) return false
        val (code, out) = run("reg", "query", RUN_KEY, "/v", VALUE)
        return code == 0 && out.contains(VALUE)
    }

    /** 写入 / 移除自启项，返回是否成功 */
    fun set(enable: Boolean): Boolean {
        val exe = exePath() ?: return false
        return if (enable) {
            val (code, _) = run("reg", "add", RUN_KEY, "/v", VALUE, "/t", "REG_SZ", "/d", "\"$exe\"", "/f")
            code == 0
        } else {
            val (code, _) = run("reg", "delete", RUN_KEY, "/v", VALUE, "/f")
            code == 0
        }
    }

    private fun run(vararg cmd: String): Pair<Int, String> = runCatching {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val done = p.waitFor(8, java.util.concurrent.TimeUnit.SECONDS)
        if (!done) p.destroyForcibly()
        val text = p.inputStream.readBytes().toString(Charsets.UTF_8)
        (if (done) p.exitValue() else -1) to text
    }.getOrDefault(-1 to "")
}
