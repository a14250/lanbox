package com.lanbox.fileshare.net

import com.lanbox.fileshare.data.ServerConfig
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPSClient
import org.apache.commons.net.util.TrustManagerUtils
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/** FTP / FTPS 客户端（FTPS 走 AUTH TLS + PROT P，数据通道同样加密） */
class FtpRemote(private val cfg: ServerConfig) : RemoteClient {

    private val client: FTPClient =
        if (cfg.type == "ftps") FTPSClient("TLS", false) else FTPClient()

    private var base = ""

    override fun connect() {
        try {
            // 关键：编码一定要在 connect 之前设。connect 之后再设，控制流读写器已按默认
            // ISO-8859-1 建好，中文文件名会被写成 "?"，Windows 服务端会判为非法路径
            client.setControlEncoding("UTF-8")
            client.connectTimeout = 10_000
            client.defaultTimeout = 15_000
            if (client is FTPSClient && cfg.allowSelfSigned) {
                // 自签证书：只接受本次连接，不写全局信任库
                client.trustManager = TrustManagerUtils.getAcceptAllTrustManager()
            }
            client.connect(cfg.host, cfg.port)
            if (client is FTPSClient) {
                // commons-net 的显式模式在 connect() 中已完成 AUTH TLS，这里只需设定保护级别
                client.execPBSZ(0)
                client.execPROT("P")
            }
            val ok = if (cfg.user.isBlank()) {
                client.login("anonymous", "anonymous")
            } else {
                client.login(cfg.user, cfg.password)
            }
            if (!ok) throw RemoteException("登录失败，请检查账号密码（服务器返回 ${client.replyCode}）")
            // 吞吐关键：1MB 收发缓冲 + 关闭 Nagle 延迟
            client.bufferSize = 1 shl 20
            client.enterLocalPassiveMode()
            client.setFileType(FTP.BINARY_FILE_TYPE)
            base = cfg.path.trim().trim('/')
        } catch (e: RemoteException) {
            throw e
        } catch (e: Exception) {
            throw RemoteException("连接失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun full(path: String): String {
        val joined = joinPath(base, path)
        return if (joined.isEmpty()) "/" else "/$joined"
    }

    override fun list(path: String): List<RemoteEntry> {
        val files = client.listFiles(full(path))
            ?: throw RemoteException("读取目录失败：${client.replyString?.trim()}")
        return files.filter { it.name != "." && it.name != ".." }
            .map {
                RemoteEntry(
                    name = it.name,
                    isDir = it.isDirectory,
                    size = it.size,
                    modified = it.timestamp?.timeInMillis ?: 0L
                )
            }
            .sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
    }

    override fun mkdir(path: String) {
        if (client.makeDirectory(full(path))) return
        val code = client.replyCode
        // 550/521 也可能是"目录已存在"，再查一次，存在就当成功
        val reply = client.replyString?.trim()
        val exists = runCatching { client.listFiles(full(path))?.isNotEmpty() == true }.getOrDefault(false)
        if (exists || code == 257) return
        throw RemoteException("新建目录失败：${reply ?: "服务器返回 $code"}")
    }

    override fun delete(path: String, isDir: Boolean) {
        val ok = if (isDir) client.removeDirectory(full(path)) else client.deleteFile(full(path))
        if (!ok) throw RemoteException("删除失败：${client.replyString?.trim()}")
    }

    override fun download(path: String, sink: File) {
        download(path, sink) { }
    }

    override fun download(path: String, sink: File, onProgress: (Long) -> Unit) {
        val stream = client.retrieveFileStream(full(path))
            ?: throw RemoteException("下载失败：${client.replyString?.trim()}")
        var bytes = 0L
        try {
            FileOutputStream(sink).use { out ->
                val buf = ByteArray(1 shl 20)
                while (true) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    bytes += n
                    onProgress(bytes)
                }
                out.flush()
            }
        } finally {
            runCatching { stream.close() }
        }
        if (!client.completePendingCommand()) {
            throw RemoteException("下载失败：${client.replyString?.trim()}")
        }
    }

    override fun upload(file: File, remotePath: String) {
        upload(file, remotePath) { }
    }

    override fun download(path: String, sink: File, offset: Long, onProgress: (Long) -> Unit) {
        if (offset > 0) client.setRestartOffset(offset)
        val stream = client.retrieveFileStream(full(path))
            ?: throw RemoteException("下载失败：${client.replyString?.trim()}")
        var bytes = offset
        var failed = false
        try {
            FileOutputStream(sink, offset > 0).use { out ->
                val buf = ByteArray(1 shl 20)
                while (true) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    bytes += n
                    onProgress(bytes)
                }
                out.flush()
            }
        } catch (t: Throwable) {
            failed = true
            // 先关数据连接，服务端随即回 426，把它消费掉，否则下一条命令会读到旧回复
            runCatching { stream.close() }
            runCatching { client.completePendingCommand() }
            throw t
        } finally {
            runCatching { stream.close() }
            runCatching { client.setRestartOffset(0) }
        }
        val completed = runCatching { client.completePendingCommand() }.getOrDefault(false)
        if (!completed && !failed) throw RemoteException("下载失败：${client.replyString?.trim()}")
    }

    override fun upload(file: File, remotePath: String, offset: Long, onProgress: (Long) -> Unit) {
        if (offset > 0) client.setRestartOffset(offset)
        val stream = client.storeFileStream(full(remotePath))
            ?: throw RemoteException("上传失败：${client.replyString?.trim()}")
        var bytes = offset
        var failed = false
        try {
            FileInputStream(file).use { input ->
                if (offset > 0) input.skip(offset)
                val buf = ByteArray(1 shl 20)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    stream.write(buf, 0, n)
                    bytes += n
                    onProgress(bytes)
                }
                stream.flush()
            }
        } catch (t: Throwable) {
            failed = true
            // 先关数据连接，服务端随即回 426，把它消费掉，否则下一条命令会读到旧回复
            runCatching { stream.close() }
            runCatching { client.completePendingCommand() }
            throw t
        } finally {
            runCatching { stream.close() }
            runCatching { client.setRestartOffset(0) }
        }
        val completed = runCatching { client.completePendingCommand() }.getOrDefault(false)
        if (!completed && !failed) throw RemoteException("上传失败：${client.replyString?.trim()}")
    }

    override fun upload(file: File, remotePath: String, onProgress: (Long) -> Unit) {
        val stream = client.storeFileStream(full(remotePath))
            ?: throw RemoteException("上传失败：${client.replyString?.trim()}")
        var bytes = 0L
        try {
            FileInputStream(file).use { input ->
                val buf = ByteArray(1 shl 20)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    stream.write(buf, 0, n)
                    bytes += n
                    onProgress(bytes)
                }
                stream.flush()
            }
        } finally {
            runCatching { stream.close() }
        }
        if (!client.completePendingCommand()) {
            throw RemoteException("上传失败：${client.replyString?.trim()}")
        }
    }

    override fun rename(from: String, to: String) {
        if (!client.rename(full(from), full(to))) {
            throw RemoteException("重命名失败：${client.replyString?.trim()}")
        }
    }

    override fun abort() {
        runCatching { if (client.isConnected) client.abort() }
        runCatching { client.disconnect() }
    }

    override fun close() {
        runCatching { client.logout() }
        runCatching { client.disconnect() }
    }
}
