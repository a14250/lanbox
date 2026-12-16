package com.lanbox.win.net

import java.io.File

/** 远程目录里的一项 */
data class RemoteEntry(
    val name: String,
    val isDir: Boolean,
    val size: Long,
    val modified: Long
)

class RemoteException(message: String) : Exception(message)

/** 远端协议统一抽象：FTP / FTPS / SMB 都实现它 */
interface RemoteClient {

    /** 建立连接（阻塞，需在工作线程调用） */
    fun connect()

    /** 列出目录，path 用 "/" 分隔，"" 或 "/" 表示根 */
    fun list(path: String): List<RemoteEntry>

    fun mkdir(path: String)

    fun delete(path: String, isDir: Boolean)

    fun download(path: String, sink: File)

    fun upload(file: File, remotePath: String)

    /** 带进度回调的下载（bytes 已完成的字节数） */
    fun download(path: String, sink: File, onProgress: (Long) -> Unit) = download(path, sink)

    /** 带进度回调的上传 */
    fun upload(file: File, remotePath: String, onProgress: (Long) -> Unit) = upload(file, remotePath)

    /** 断点续传下载：从 offset 字节处继续 */
    fun download(path: String, sink: File, offset: Long, onProgress: (Long) -> Unit) =
        download(path, sink, onProgress)

    /** 断点续传上传：从 offset 字节处继续 */
    fun upload(file: File, remotePath: String, offset: Long, onProgress: (Long) -> Unit) =
        upload(file, remotePath, onProgress)

    fun rename(from: String, to: String)

    fun close()

    /** 立刻中断正在进行的数据传输（用户点终止时调用，避免等缓冲区读完才停） */
    fun abort() {}
}

internal fun joinPath(base: String, path: String): String {
    val b = base.trim().trim('/')
    val p = path.trim().trim('/')
    return when {
        b.isEmpty() && p.isEmpty() -> ""
        b.isEmpty() -> p
        p.isEmpty() -> b
        else -> "$b/$p"
    }
}

internal fun parentOf(path: String): String {
    val clean = path.trim().trim('/')
    val idx = clean.lastIndexOf('/')
    return if (idx <= 0) "" else clean.substring(0, idx)
}

internal fun nameOf(path: String): String {
    val clean = path.trim().trim('/')
    val idx = clean.lastIndexOf('/')
    return if (idx < 0) clean else clean.substring(idx + 1)
}
