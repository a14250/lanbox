package com.lanbox.win.data

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.util.Base64

/**
 * 一条传输记录的快照（不含密码）。
 * 服务器密码不落在这个文件里：恢复时按 serverId 去加密的 ServerStore 里取。
 */
data class TransferRecord(
    val id: Int,
    val displayName: String,
    val direction: String,
    val total: Long,
    val done: Long,
    val localPath: String,
    val remotePath: String,
    val status: String,
    val error: String?,
    val cleaned: Boolean,
    val startedAt: Long,
    val finishedAt: Long,
    val serverId: String,
    val serverName: String,
    val serverType: String,
    val serverHost: String,
    val serverPort: Int,
    val serverUser: String,
    val serverPath: String,
    val allowSelfSigned: Boolean
)

/** 传输记录持久化：%APPDATA%/LanBox/transfers.dat，一行一条任务，字段做 URL-safe Base64（同 ServerStore 风格） */
object TransferStore {

    private val baseDir: Path = run {
        val appData = System.getenv("APPDATA")
        val dir = if (appData != null) Paths.get(appData, "LanBox") else Paths.get(System.getProperty("user.home"), ".lanbox")
        Files.createDirectories(dir)
        dir
    }
    private val dataFile: Path = baseDir.resolve("transfers.dat")

    private val encoder: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder: Base64.Decoder = Base64.getUrlDecoder()

    private fun enc(v: String): String = encoder.encodeToString(v.toByteArray(Charsets.UTF_8))
    private fun dec(v: String): String = String(decoder.decode(v), Charsets.UTF_8)

    fun load(): List<TransferRecord> {
        if (!Files.exists(dataFile)) return emptyList()
        return runCatching {
            Files.readAllLines(dataFile, Charsets.UTF_8).filter { it.isNotBlank() }.mapNotNull { line ->
                runCatching {
                    val p = line.split("|")
                    if (p.size < 20) return@runCatching null
                    TransferRecord(
                        id = dec(p[0]).toIntOrNull() ?: return@runCatching null,
                        displayName = dec(p[1]),
                        direction = dec(p[2]),
                        total = dec(p[3]).toLongOrNull() ?: 0L,
                        done = dec(p[4]).toLongOrNull() ?: 0L,
                        localPath = dec(p[5]),
                        remotePath = dec(p[6]),
                        status = dec(p[7]),
                        error = dec(p[8]).ifBlank { null },
                        cleaned = dec(p[9]).toBoolean(),
                        startedAt = dec(p[10]).toLongOrNull() ?: 0L,
                        finishedAt = dec(p[11]).toLongOrNull() ?: 0L,
                        serverId = dec(p[12]),
                        serverName = dec(p[13]),
                        serverType = dec(p[14]),
                        serverHost = dec(p[15]),
                        serverPort = dec(p[16]).toIntOrNull() ?: 21,
                        serverUser = dec(p[17]),
                        serverPath = dec(p[18]),
                        allowSelfSigned = dec(p[19]).toBoolean()
                    )
                }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    fun save(list: List<TransferRecord>) {
        val plain = list.joinToString("\n") { r ->
            listOf(
                r.id.toString(), r.displayName, r.direction, r.total.toString(), r.done.toString(),
                r.localPath, r.remotePath, r.status, r.error ?: "", r.cleaned.toString(),
                r.startedAt.toString(), r.finishedAt.toString(),
                r.serverId, r.serverName, r.serverType, r.serverHost, r.serverPort.toString(),
                r.serverUser, r.serverPath, r.allowSelfSigned.toString()
            ).joinToString("|") { enc(it) }
        }
        val tmp = baseDir.resolve("transfers.dat.tmp")
        Files.write(tmp, plain.toByteArray(Charsets.UTF_8))
        runCatching { Files.move(tmp, dataFile, StandardCopyOption.REPLACE_EXISTING) }
            .onFailure { Files.write(dataFile, plain.toByteArray(Charsets.UTF_8)) }
    }
}
