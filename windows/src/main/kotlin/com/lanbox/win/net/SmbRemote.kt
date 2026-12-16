package com.lanbox.win.net

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.lanbox.win.data.ServerConfig
import java.io.File
import java.io.FileOutputStream

/** SMB2 / SMB3 客户端（jcifs 的替代，支持签名与 NTLM 认证） */
class SmbRemote(private val cfg: ServerConfig) : RemoteClient {

    private var client: SMBClient? = null
    private var conn: Connection? = null
    private var session: Session? = null
    private var share: DiskShare? = null
    private var shareName = ""
    private var base = ""

    override fun connect() {
        val parts = cfg.path.trim().trim('/').split("/").filter { it.isNotEmpty() }
        shareName = parts.firstOrNull() ?: throw RemoteException("请填写共享名，例如 share 或 D")
        base = if (parts.size > 1) parts.drop(1).joinToString("/") else ""

        try {
            val c = SMBClient()
            val cn = c.connect(cfg.host, cfg.port)
            conn = cn
            client = c
            val ctx = AuthenticationContext(cfg.user, cfg.password.toCharArray(), null)
            val s = cn.authenticate(ctx)
            session = s
            val sh = s.connectShare(shareName)
            if (sh !is DiskShare) throw RemoteException("该共享不是磁盘共享，无法浏览")
            share = sh
        } catch (e: RemoteException) {
            throw e
        } catch (e: Exception) {
            throw RemoteException("连接失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun disk(): DiskShare = share ?: throw RemoteException("尚未连接")

    private fun winPath(path: String): String =
        joinPath(base, path).replace('/', '\\')

    override fun list(path: String): List<RemoteEntry> {
        val p = winPath(path)
        val entries = try {
            disk().list(p)
        } catch (e: Exception) {
            throw RemoteException("读取目录失败：${e.message ?: "共享名或子目录不正确"}")
        }
        return entries.filter { it.fileName != "." && it.fileName != ".." }
            .map {
                val dir = (it.fileAttributes and 0x0010L) != 0L
                RemoteEntry(
                    name = it.fileName,
                    isDir = dir,
                    size = it.endOfFile,
                    modified = runCatching { it.lastWriteTime.toEpochMillis() }.getOrDefault(0L)
                )
            }
            .sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
    }

    override fun mkdir(path: String) {
        try {
            disk().mkdir(winPath(path))
        } catch (e: Exception) {
            throw RemoteException("新建目录失败：${e.message}")
        }
    }

    override fun delete(path: String, isDir: Boolean) {
        try {
            if (isDir) disk().rmdir(winPath(path), false) else disk().rm(winPath(path))
        } catch (e: Exception) {
            throw RemoteException("删除失败：${e.message}")
        }
    }

    override fun download(path: String, sink: File) {
        download(path, sink) { }
    }

    override fun download(path: String, sink: File, onProgress: (Long) -> Unit) {
        val sh = disk()
        val file = sh.openFile(
            winPath(path),
            setOf(AccessMask.GENERIC_READ),
            null,
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            null
        )
        try {
            FileOutputStream(sink).use { out ->
                val buf = ByteArray(1 shl 20)
                var offset = 0L
                while (true) {
                    val n = file.read(buf, offset)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    offset += n
                    onProgress(offset)
                }
                out.flush()
            }
        } finally {
            runCatching { file.close() }
        }
    }

    override fun upload(file: File, remotePath: String) {
        upload(file, remotePath) { }
    }

    override fun download(path: String, sink: File, offset: Long, onProgress: (Long) -> Unit) {
        val sh = disk()
        val file = sh.openFile(
            winPath(path),
            setOf(AccessMask.GENERIC_READ),
            null,
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            null
        )
        try {
            FileOutputStream(sink, offset > 0).use { out ->
                val buf = ByteArray(1 shl 20)
                var off = offset
                while (true) {
                    val n = file.read(buf, off)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    off += n
                    onProgress(off)
                }
                out.flush()
            }
        } finally {
            runCatching { file.close() }
        }
    }

    override fun upload(file: File, remotePath: String, offset: Long, onProgress: (Long) -> Unit) {
        val sh = disk()
        val target = sh.openFile(
            winPath(remotePath),
            setOf(AccessMask.GENERIC_WRITE, AccessMask.GENERIC_READ),
            setOf(FileAttributes.FILE_ATTRIBUTE_NORMAL),
            SMB2ShareAccess.ALL,
            if (offset > 0) SMB2CreateDisposition.FILE_OPEN_IF else SMB2CreateDisposition.FILE_OVERWRITE_IF,
            null
        )
        try {
            file.inputStream().use { input ->
                if (offset > 0) input.skip(offset)
                val buf = ByteArray(1 shl 20)
                var pos = offset
                while (true) {
                    var n = 0
                    while (n < buf.size) {
                        val r = input.read(buf, n, buf.size - n)
                        if (r <= 0) break
                        n += r
                        onProgress(pos + n)
                    }
                    if (n <= 0) break
                    target.write(if (n == buf.size) buf else buf.copyOf(n), pos)
                    pos += n
                }
            }
        } finally {
            runCatching { target.close() }
        }
    }

    override fun upload(file: File, remotePath: String, onProgress: (Long) -> Unit) {
        val sh = disk()
        val target = sh.openFile(
            winPath(remotePath),
            setOf(AccessMask.GENERIC_WRITE, AccessMask.GENERIC_READ),
            setOf(FileAttributes.FILE_ATTRIBUTE_NORMAL),
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OVERWRITE_IF,
            null
        )
        try {
            file.inputStream().use { input ->
                val buf = ByteArray(1 shl 20)
                var offset = 0L
                while (true) {
                    var n = 0
                    while (n < buf.size) {
                        val r = input.read(buf, n, buf.size - n)
                        if (r <= 0) break
                        n += r
                        onProgress(offset + n)
                    }
                    if (n <= 0) break
                    target.write(if (n == buf.size) buf else buf.copyOf(n), offset)
                    offset += n
                }
            }
        } finally {
            runCatching { target.close() }
        }
    }

    override fun rename(from: String, to: String) {
        throw RemoteException("SMB 重命名暂未开放，请用电脑端操作")
    }

    /** 直接断开底层连接：阻塞中的读会立刻抛异常，起到"终止"效果 */
    override fun abort() {
        runCatching { conn?.close() }
    }

    override fun close() {
        runCatching { share?.close() }
        runCatching { session?.close() }
        runCatching { client?.close() }
        share = null
        session = null
        client = null
        conn = null
    }
}
