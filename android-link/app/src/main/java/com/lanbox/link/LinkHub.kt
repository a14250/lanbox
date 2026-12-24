package com.lanbox.link

import android.content.Context
import com.lanbox.link.net.LinkItem
import com.lanbox.link.net.LinkShareServer
import com.lanbox.link.net.LinkStore
import java.io.File

/**
 * 进程内共享的直链服务状态：界面和前台服务都从这里拿同一个 LinkShareServer。
 * 只用最简单的同步，不做多余抽象。
 */
object LinkHub {

    @Volatile
    var server: LinkShareServer? = null
        private set

    @Volatile
    var port: Int = 9334
        private set

    @Volatile
    var lastError: String? = null
        private set

    /** 存档与状态都用 App 私有目录，卸载即清 */
    fun init(context: Context) {
        LinkStore.rootOverride = File(context.filesDir, "links")
        val prefs = context.getSharedPreferences("link", Context.MODE_PRIVATE)
        port = prefs.getInt("port", 9334)
    }

    fun setPort(context: Context, p: Int) {
        port = p.coerceIn(1024, 65535)
        context.getSharedPreferences("link", Context.MODE_PRIVATE)
            .edit().putInt("port", port).apply()
    }

    /** 起服务并把存档里的任务挂回去；已经在跑就直接返回 true */
    @Synchronized
    fun ensureStarted(): Boolean {
        server?.let { if (it.running) return true; it.stop() }
        val srv = LinkShareServer(port)
        LinkStore.load().forEach { srv.restore(it) }
        val ok = srv.start()
        lastError = srv.lastError
        server = srv
        if (ok) persist()
        return ok
    }

    @Synchronized
    fun stop() {
        server?.stop()
        lastError = null
    }

    fun items(): List<LinkItem> = server?.list() ?: emptyList()

    fun persist() {
        LinkStore.save(server?.list() ?: emptyList())
    }

    val running: Boolean get() = server?.running == true
}
