package com.lanbox.fileshare.net

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lanbox.fileshare.App
import com.lanbox.fileshare.data.ServerConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class TStatus { QUEUED, RUNNING, PAUSED, DONE, FAILED, CANCELLED }

class TransferTask(
    val id: Int,
    val displayName: String,
    val direction: String,     // UP / DOWN
    val total: Long,
    val localPath: String,
    val remotePath: String,
    val cfg: ServerConfig
) {
    var done by mutableStateOf(0L)
    var status by mutableStateOf(TStatus.QUEUED)
    var error by mutableStateOf<String?>(null)
    var speed by mutableStateOf(0L)
    val cancelled = AtomicBoolean(false)
    val paused = AtomicBoolean(false)

    /** 当前连接：终止时用它强制断开 */
    @Volatile var client: RemoteClient? = null
    /** 残留文件是否已清理 */
    var cleaned by mutableStateOf(false)

    val localFile: File get() = File(localPath)
    val parentDir: File? get() = localFile.parentFile

    val progress: Int
        get() = when {
            status == TStatus.DONE -> 100
            total <= 0 -> 0
            else -> ((done * 100) / total).toInt().coerceIn(0, 100)
        }
}

/**
 * 全局传输队列：最多 2 个并发，每个任务独立连接。
 * 支持暂停 / 继续（从已传字节处断点续传，FTP 走 REST、SMB 按偏移读写）。
 */
object Transfers {

    private val main = Handler(Looper.getMainLooper())
    private val seq = AtomicInteger(1)
    private val pool = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "lanbox-transfer").apply { isDaemon = true }
    }

    val tasks = mutableStateListOf<TransferTask>()

    var onFinished: ((TransferTask) -> Unit)? = null

    val activeCount: Int
        get() = tasks.count { it.status == TStatus.RUNNING || it.status == TStatus.QUEUED }

    // ---------------- 传输记录持久化 ----------------
    private const val PREFS = "transfer_history"
    private const val KEY = "tasks"
    private var appContext: Context? = null
    private var persistScheduled = false
    private var restored = false

    /** 启动时从本地恢复历史记录：上次没跑完的统一变成「已暂停」，点继续即可断点续传 */
    fun init(context: Context) {
        if (restored) return
        restored = true
        appContext = context.applicationContext
        val raw = runCatching {
            appContext!!.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        }.getOrNull() ?: return
        val list = runCatching {
            val arr = JSONArray(raw)
            val servers = runCatching { App.instance.store.list() }.getOrDefault(emptyList())
            val out = ArrayList<TransferTask>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val serverId = o.optString("serverId")
                // 密码不落盘：优先按 id 找回完整配置；服务器已删则用不含密码的快照（只能看记录/删记录）
                val cfg = servers.find { it.id == serverId } ?: ServerConfig(
                    id = serverId.ifEmpty { "restored-" + o.optInt("id") },
                    name = o.optString("serverName"),
                    type = o.optString("serverType", "ftp"),
                    host = o.optString("serverHost"),
                    port = o.optInt("serverPort", 21),
                    user = o.optString("serverUser"),
                    password = "",
                    path = o.optString("serverPath", ""),
                    allowSelfSigned = o.optBoolean("allowSelfSigned", true),
                    readOnly = o.optBoolean("readOnly", false)
                )
                val t = TransferTask(
                    id = o.optInt("id"),
                    displayName = o.optString("displayName"),
                    direction = o.optString("direction", "DOWN"),
                    total = o.optLong("total"),
                    localPath = o.optString("localPath"),
                    remotePath = o.optString("remotePath"),
                    cfg = cfg
                )
                val st = runCatching { TStatus.valueOf(o.optString("status", "PAUSED")) }.getOrDefault(TStatus.PAUSED)
                t.status = when (st) {
                    TStatus.RUNNING, TStatus.QUEUED, TStatus.PAUSED -> TStatus.PAUSED
                    else -> st
                }
                t.done = o.optLong("done")
                t.error = o.optString("error").takeIf { it.isNotEmpty() && it != "null" }
                t.cleaned = o.optBoolean("cleaned", false)
                if (t.status == TStatus.DONE && t.total > 0) t.done = t.total
                out.add(t)
            }
            out
        }.getOrDefault(emptyList())
        if (list.isNotEmpty()) {
            tasks.addAll(list)
            seq.set((list.maxOfOrNull { it.id } ?: 0) + 1)
        }
    }

    /** 节流写入：进度每 250ms 刷一次，落盘最多每 400ms 一次 */
    private fun persistSoon() {
        if (appContext == null || persistScheduled) return
        persistScheduled = true
        main.postDelayed({ persistScheduled = false; persistNow() }, 400)
    }

    private fun persistNow() {
        val ctx = appContext ?: return
        val arr = JSONArray()
        tasks.forEach { t ->
            arr.put(JSONObject().apply {
                put("id", t.id)
                put("displayName", t.displayName)
                put("direction", t.direction)
                put("total", t.total)
                put("done", t.done)
                put("localPath", t.localPath)
                put("remotePath", t.remotePath)
                put("status", t.status.name)
                put("error", t.error ?: "")
                put("cleaned", t.cleaned)
                put("serverId", t.cfg.id)
                put("serverName", t.cfg.name)
                put("serverType", t.cfg.type)
                put("serverHost", t.cfg.host)
                put("serverPort", t.cfg.port)
                put("serverUser", t.cfg.user)
                put("serverPath", t.cfg.path)
                put("allowSelfSigned", t.cfg.allowSelfSigned)
                put("readOnly", t.cfg.readOnly)
            })
        }
        runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
        }
    }

    fun submit(cfg: ServerConfig, direction: String, remotePath: String, local: File, total: Long, name: String): TransferTask {
        val t = TransferTask(seq.getAndIncrement(), name, direction, total, local.absolutePath, remotePath, cfg)
        main.post { tasks.add(0, t); persistSoon() }
        pool.submit { run(t, 0) }
        return t
    }

    private fun run(t: TransferTask, startFrom: Long) {
        if (t.cancelled.get()) {
            main.post { t.status = TStatus.CANCELLED; persistSoon() }
            return
        }
        t.paused.set(false)
        main.post { t.status = TStatus.RUNNING; persistSoon() }

        var lastBytes = startFrom
        var lastTick = System.currentTimeMillis()
        var lastNotify = 0L

        val progress: (Long) -> Unit = { bytes ->
            if (t.cancelled.get()) throw CancelledTransfer()
            if (t.paused.get()) throw PausedTransfer()
            val now = System.currentTimeMillis()
            val speed = if (now - lastTick >= 500) {
                val s = ((bytes - lastBytes) * 1000) / (now - lastTick)
                lastBytes = bytes
                lastTick = now
                s
            } else t.speed
            if (now - lastNotify >= 250) {
                lastNotify = now
                main.post {
                    t.done = bytes
                    t.speed = speed
                    persistSoon()
                }
            }
        }

        // 断线自愈：连接失败或传输中断时，最多续传重试 3 次
        var attempt = 0
        var from = startFrom
        while (true) {
            val client = try {
                (if (t.cfg.type == "smb") SmbRemote(t.cfg) else FtpRemote(t.cfg)).also { it.connect() }
            } catch (e: Exception) {
                null
            }
            if (client == null) {
                attempt++
                if (attempt < 3 && !t.cancelled.get() && !t.paused.get()) {
                    main.post { t.error = "连接失败，2 秒后重试（$attempt/3）"; persistSoon() }
                    runCatching { Thread.sleep(2000) }
                    continue
                }
                main.post {
                    t.status = if (t.cancelled.get()) TStatus.CANCELLED else TStatus.FAILED
                    t.error = "连接失败"
                    t.speed = 0
                    persistSoon()
                }
                cleanup(t)
                return
            }

            t.client = client
            try {
                val local = File(t.localPath)
                if (t.direction == "UP") {
                    client.upload(local, t.remotePath, from, progress)
                } else {
                    local.parentFile?.mkdirs()
                    client.download(t.remotePath, local, from, progress)
                }
                runCatching { client.close() }
                t.client = null
                main.post {
                    t.status = TStatus.DONE
                    t.done = if (t.total > 0) t.total else t.done
                    t.speed = 0
                    t.error = null
                    onFinished?.invoke(t)
                    persistSoon()
                }
                return
            } catch (e: PausedTransfer) {
                runCatching { client.close() }
                t.client = null
                main.post { t.status = TStatus.PAUSED; t.speed = 0; persistSoon() }
                return
            } catch (e: CancelledTransfer) {
                runCatching { client.close() }
                t.client = null
                main.post { t.status = TStatus.CANCELLED; t.speed = 0; persistSoon() }
                cleanup(t)
                return
            } catch (e: Exception) {
                runCatching { client.close() }
                t.client = null
                attempt++
                from = t.done
                if (attempt < 3 && !t.cancelled.get() && !t.paused.get()) {
                    main.post {
                        t.error = "连接中断，正在续传（$attempt/3）"
                        persistSoon()
                    }
                    runCatching { Thread.sleep(2000) }
                    continue
                }
                main.post {
                    if (t.cancelled.get()) {
                        t.status = TStatus.CANCELLED
                    } else {
                        t.status = TStatus.FAILED
                        t.error = e.message ?: e.javaClass.simpleName
                    }
                    t.speed = 0
                    persistSoon()
                }
                cleanup(t)
                return
            }
        }
    }

    fun pause(t: TransferTask) {
        when (t.status) {
            TStatus.QUEUED -> t.status = TStatus.PAUSED
            TStatus.RUNNING -> t.paused.set(true)
            else -> return
        }
        persistSoon()
    }

    fun resume(t: TransferTask) {
        if (t.status != TStatus.PAUSED) return
        t.status = TStatus.QUEUED
        pool.submit { run(t, t.done) }
        persistSoon()
    }

    /** 终止：先停下传输，再清理残留文件（下载删本地半截文件，上传删远端半截文件） */
    fun cancel(t: TransferTask) {
        t.cancelled.set(true)
        when (t.status) {
            TStatus.QUEUED, TStatus.PAUSED -> {
                t.status = TStatus.CANCELLED
                t.speed = 0
                persistSoon()
                cleanup(t)
            }
            TStatus.RUNNING -> {
                // 强制断开数据通道，让工作线程立刻退出；清理等工作线程结束时统一做，避免抢文件句柄
                val c = t.client
                if (c != null) pool.submit { runCatching { c.abort() } }
            }
            else -> {}
        }
    }

    /** 删除任务：还在跑就先终止并清理，再删本地文件、移除记录 */
    fun removeTask(t: TransferTask, deleteLocal: Boolean = true) {
        if (t.status == TStatus.RUNNING || t.status == TStatus.QUEUED) {
            cancel(t)
        }
        val f = t.localFile
        if (deleteLocal && t.direction == "DOWN" && f.exists() && f.isFile) {
            f.delete()
        }
        tasks.remove(t)
        persistSoon()
    }

    /** 清理残留；已完整传完的文件不动 */
    private fun cleanup(t: TransferTask) {
        main.post {
            if (t.direction == "DOWN") {
                val f = t.localFile
                val complete = t.total > 0 && t.done >= t.total
                if (!complete) {
                    if (f.exists()) runCatching { f.delete() }
                    t.cleaned = true
                }
            } else {
                // 上传：删远端半截文件，失败不打扰用户
                val unfinished = t.done > 0 && (t.total <= 0 || t.done < t.total)
                persistSoon()
                if (unfinished) {
                    t.cleaned = runCatching {
                        val c: RemoteClient = if (t.cfg.type == "smb") SmbRemote(t.cfg) else FtpRemote(t.cfg)
                        c.connect()
                        try { c.delete(t.remotePath, false) } finally { runCatching { c.close() } }
                        true
                    }.getOrDefault(false)
                }
            }
        }
    }

    fun clearFinished() {
        tasks.removeAll {
            it.status == TStatus.DONE || it.status == TStatus.FAILED ||
                it.status == TStatus.CANCELLED || it.status == TStatus.PAUSED
        }
        persistSoon()
    }
}

class CancelledTransfer : Exception("已取消")

class PausedTransfer : Exception("已暂停")
