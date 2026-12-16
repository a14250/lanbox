package com.lanbox.win.net

import com.lanbox.win.data.ServerConfig
import com.lanbox.win.data.ServerStore
import com.lanbox.win.data.TransferRecord
import com.lanbox.win.data.TransferStore
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class TransferStatus { QUEUED, RUNNING, PAUSED, DONE, FAILED, CANCELLED }

/** 一条传输任务 */
class TransferTask(
    val id: Int,
    val displayName: String,
    val direction: String,      // UP / DOWN
    val total: Long,
    val localPath: String,
    val remotePath: String,
    val cfg: ServerConfig
) {
    @Volatile var done: Long = 0
    @Volatile var status: TransferStatus = TransferStatus.QUEUED
    @Volatile var error: String? = null
    @Volatile var speed: Long = 0
    @Volatile var startedAt: Long = 0
    @Volatile var finishedAt: Long = 0
    val cancelled = AtomicBoolean(false)
    val paused = AtomicBoolean(false)

    /** 当前正在用的连接，终止时用它强制中断 */
    @Volatile var client: RemoteClient? = null
    /** 终止/失败后残留文件是否已清理 */
    @Volatile var cleaned: Boolean = false

    val localFile: File get() = File(localPath)
    val parentDir: File? get() = localFile.parentFile

    val progress: Int
        get() = when {
            status == TransferStatus.DONE -> 100
            total <= 0 -> 0
            else -> ((done * 100) / total).toInt().coerceIn(0, 100)
        }
}

/**
 * 传输任务队列：最多同时 3 条，每条任务自己建一条连接（FTP 控制通道不并发复用）。
 * 支持暂停/继续：继续时从已传字节处断点续传（FTP 走 REST，SMB 按偏移读写）。
 */
class TransferManager(private val onUpdate: () -> Unit) {

    private val seq = AtomicInteger(1)
    private val pool = Executors.newFixedThreadPool(3) { r ->
        Thread(r, "lanbox-transfer").apply { isDaemon = true }
    }

    val tasks: MutableList<TransferTask> = java.util.Collections.synchronizedList(ArrayList())

    // ---------------- 记录持久化 ----------------

    private val saveLock = Any()

    @Volatile
    private var lastSaveAt = 0L

    /** 把当前全部任务写成一行一条存盘（节流：非 force 时最多每 700ms 写一次） */
    private fun persist(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastSaveAt < 700) return
        lastSaveAt = now
        synchronized(saveLock) {
            runCatching {
                val snapshot = synchronized(tasks) { tasks.toList() }
                TransferStore.save(snapshot.map { t ->
                    TransferRecord(
                        id = t.id, displayName = t.displayName, direction = t.direction,
                        total = t.total, done = t.done, localPath = t.localPath, remotePath = t.remotePath,
                        status = t.status.name, error = t.error, cleaned = t.cleaned,
                        startedAt = t.startedAt, finishedAt = t.finishedAt,
                        serverId = t.cfg.id, serverName = t.cfg.name, serverType = t.cfg.type,
                        serverHost = t.cfg.host, serverPort = t.cfg.port, serverUser = t.cfg.user,
                        serverPath = t.cfg.path, allowSelfSigned = t.cfg.allowSelfSigned
                    )
                })
            }
        }
    }

    private fun changed(force: Boolean = false) {
        onUpdate()
        persist(force)
    }

    /** 启动时恢复上次的记录：传输中/排队的标成「已暂停」，文件还在就能从断点继续 */
    private fun restore() {
        val saved = runCatching { TransferStore.load() }.getOrDefault(emptyList())
        if (saved.isEmpty()) return
        val servers = runCatching { ServerStore.load() }.getOrDefault(emptyList())
        var maxId = 0
        saved.forEach { r ->
            runCatching {
                val cfg = servers.firstOrNull { it.id == r.serverId } ?: ServerConfig(
                    id = r.serverId, name = r.serverName, type = r.serverType, host = r.serverHost,
                    port = r.serverPort, user = r.serverUser, password = "", path = r.serverPath,
                    allowSelfSigned = r.allowSelfSigned
                )
                val t = TransferTask(r.id, r.displayName, r.direction, r.total, r.localPath, r.remotePath, cfg)
                t.done = r.done
                t.error = r.error
                t.cleaned = r.cleaned
                t.startedAt = r.startedAt
                t.finishedAt = r.finishedAt
                t.status = when (r.status) {
                    "DONE" -> TransferStatus.DONE
                    "FAILED" -> TransferStatus.FAILED
                    "CANCELLED" -> TransferStatus.CANCELLED
                    else -> TransferStatus.PAUSED   // PAUSED / RUNNING / QUEUED 统一按已暂停恢复
                }
                tasks.add(t)
                if (r.id > maxId) maxId = r.id
            }
        }
        seq.set(maxId + 1)
    }

    init { restore() }

    val activeCount: Int
        get() = tasks.count {
            it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED
        }

    fun submit(cfg: ServerConfig, direction: String, remotePath: String, local: File, total: Long, name: String): TransferTask {
        val t = TransferTask(seq.getAndIncrement(), name, direction, total, local.absolutePath, remotePath, cfg)
        tasks.add(0, t)
        changed(true)
        pool.submit { run(t, 0) }
        return t
    }

    private fun run(t: TransferTask, startFrom: Long) {
        if (t.cancelled.get()) {
            t.status = TransferStatus.CANCELLED
            changed()
            return
        }
        t.paused.set(false)
        t.status = TransferStatus.RUNNING
        t.done = startFrom
        t.startedAt = System.currentTimeMillis()
        changed()

        var lastBytes = startFrom
        var lastTick = System.currentTimeMillis()
        var lastNotify = 0L

        val progress = { bytes: Long ->
            if (t.cancelled.get()) throw CancelledException()
            if (t.paused.get()) throw PausedException()
            t.done = bytes
            val now = System.currentTimeMillis()
            if (now - lastTick >= 500) {
                t.speed = ((bytes - lastBytes) * 1000) / (now - lastTick)
                lastBytes = bytes
                lastTick = now
            }
            if (now - lastNotify >= 250) {
                lastNotify = now
                changed()
            }
        }

        val client = try {
            (if (t.cfg.type == "smb") SmbRemote(t.cfg) else FtpRemote(t.cfg)).also { it.connect() }
        } catch (e: Exception) {
            t.status = TransferStatus.FAILED
            t.error = e.message ?: e.javaClass.simpleName
            changed()
            return
        }

        t.client = client

        try {
            val local = t.localFile
            if (t.direction == "UP") {
                client.upload(local, t.remotePath, startFrom, progress)
            } else {
                local.parentFile?.mkdirs()
                client.download(t.remotePath, local, startFrom, progress)
            }
            t.status = TransferStatus.DONE
            t.done = if (t.total > 0) t.total else t.done
            t.speed = 0
        } catch (e: PausedException) {
            t.status = TransferStatus.PAUSED
            t.speed = 0
        } catch (e: CancelledException) {
            t.status = TransferStatus.CANCELLED
            t.speed = 0
        } catch (e: Exception) {
            // 用户点了终止导致的连接被强行断开，算"已终止"而不是失败
            if (t.cancelled.get()) {
                t.status = TransferStatus.CANCELLED
            } else {
                t.status = TransferStatus.FAILED
                t.error = e.message ?: e.javaClass.simpleName
            }
            t.speed = 0
        } finally {
            runCatching { client.close() }
            t.client = null
            // 只在没传完的情况下清理，避免误删完整文件
            if (t.status != TransferStatus.DONE && t.status != TransferStatus.PAUSED) {
                cleanup(t)
            }
            t.finishedAt = System.currentTimeMillis()
            changed(true)
        }
    }

    fun pause(t: TransferTask) {
        when (t.status) {
            TransferStatus.QUEUED -> t.status = TransferStatus.PAUSED
            TransferStatus.RUNNING -> t.paused.set(true)
            else -> return
        }
        changed(true)
    }

    fun resume(t: TransferTask) {
        if (t.status != TransferStatus.PAUSED) return
        t.status = TransferStatus.QUEUED
        changed(true)
        pool.submit { run(t, t.done) }
    }

    /** 终止：先停下传输，再删掉残留文件（下载删本地半截文件，上传删远端半截文件） */
    fun cancel(t: TransferTask) {
        t.cancelled.set(true)
        when (t.status) {
            TransferStatus.QUEUED, TransferStatus.PAUSED -> {
                t.status = TransferStatus.CANCELLED
                t.speed = 0
                // 没有连接在跑，直接清理
                cleanup(t)
                changed(true)
            }
            TransferStatus.RUNNING -> {
                // 先强制断开，让工作线程立刻从阻塞读里退出来；清理交给工作线程结束时做，
                // 这样不会和正在写的文件抢句柄
                val c = t.client
                if (c != null) pool.submit { runCatching { c.abort() } }
            }
            else -> {}
        }
    }

    /** 删除任务记录：如果还在跑，先终止并清理，再移除 */
    fun removeTask(t: TransferTask, deleteLocal: Boolean = true) {
        if (t.status == TransferStatus.RUNNING || t.status == TransferStatus.QUEUED) {
            cancel(t)
        } else if (deleteLocal) {
            runCatching { if (t.direction == "DOWN" && t.localFile.exists()) t.localFile.delete() }
        }
        tasks.remove(t)
        changed(true)
    }

    /**
     * 清理残留。下载任务删本地半截文件；上传任务另开一条连接删远端半截文件。
     * 已完整传完的文件不会动。
     */
    private fun cleanup(t: TransferTask) {
        var ok = true
        if (t.direction == "DOWN") {
            val f = t.localFile
            val complete = t.total > 0 && t.done >= t.total
            // 已经传完整的文件不能删，其余（半截、0 字节、长度未知）一律清掉
            ok = if (complete) true
            else if (f.exists()) runCatching { f.delete() }.getOrDefault(false)
            else true
        } else if (t.done > 0 && (t.total <= 0 || t.done < t.total)) {
            ok = runCatching {
                val c: RemoteClient = if (t.cfg.type == "smb") SmbRemote(t.cfg) else FtpRemote(t.cfg)
                c.connect()
                try { c.delete(t.remotePath, false) } finally { runCatching { c.close() } }
                true
            }.getOrDefault(false)
        }
        t.cleaned = ok
    }

    fun clearFinished() {
        tasks.removeIf {
            it.status == TransferStatus.DONE ||
                it.status == TransferStatus.FAILED ||
                it.status == TransferStatus.CANCELLED ||
                it.status == TransferStatus.PAUSED
        }
        changed()
    }
}

class CancelledException : Exception("已取消")

class PausedException : Exception("已暂停")
