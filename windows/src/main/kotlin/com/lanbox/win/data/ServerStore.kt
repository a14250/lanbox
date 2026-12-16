package com.lanbox.win.data

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class ServerConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: String,          // ftp / ftps / smb
    val host: String,
    val port: Int,
    val user: String,
    val password: String,
    val path: String = "",
    val allowSelfSigned: Boolean = true
) {
    val typeLabel: String
        get() = when (type) {
            "ftps" -> "FTPS 加密"
            "smb" -> "SMB 共享"
            else -> "FTP"
        }

    val address: String get() = "$host:$port"
}

/**
 * 配置加密存放：AES-256/GCM，密钥保存在同目录 .key 文件（Windows 下由用户目录权限保护）。
 * 文件内容整体加密，用记事本打开只会看到 base64 乱码。
 */
object ServerStore {

    private val baseDir: Path = run {
        val appData = System.getenv("APPDATA")
        val dir = if (appData != null) Paths.get(appData, "LanBox") else Paths.get(System.getProperty("user.home"), ".lanbox")
        Files.createDirectories(dir)
        dir
    }

    private val dataFile: Path = baseDir.resolve("servers.dat")
    private val keyFile: Path = baseDir.resolve(".key")

    private fun key(): SecretKeySpec {
        if (!Files.exists(keyFile)) {
            val raw = ByteArray(32)
            SecureRandom().nextBytes(raw)
            Files.write(keyFile, Base64.getEncoder().encode(raw))
        }
        val raw = Base64.getDecoder().decode(String(Files.readAllBytes(keyFile)).trim())
        return SecretKeySpec(raw, "AES")
    }

    fun load(): List<ServerConfig> {
        if (!Files.exists(dataFile)) return emptyList()
        return runCatching {
            val bytes = Files.readAllBytes(dataFile)
            if (bytes.size < 12) return emptyList()
            val iv = bytes.copyOfRange(0, 12)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            val plain = String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
            plain.lines().filter { it.isNotBlank() }.mapNotNull { decodeLine(it) }
        }.getOrDefault(emptyList())
    }

    fun save(list: List<ServerConfig>) {
        val plain = list.joinToString("\n") { encodeLine(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        cipher.init(Cipher.ENCRYPT_MODE, key(), GCMParameterSpec(128, iv))
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        Files.write(dataFile, iv + body)
    }

    fun add(cfg: ServerConfig) = save(load() + cfg)

    /** 修改：按 id 覆盖原记录（id 保持不变） */
    fun update(cfg: ServerConfig) = save(load().map { if (it.id == cfg.id) cfg else it })

    fun remove(id: String) = save(load().filterNot { it.id == id })

    private fun encodeLine(s: ServerConfig): String {
        val enc = { v: String -> Base64.getUrlEncoder().encodeToString(v.toByteArray(Charsets.UTF_8)) }
        return listOf(
            s.id, s.name, s.type, s.host, s.port.toString(), s.user, s.password, s.path,
            s.allowSelfSigned.toString()
        ).joinToString("|") { enc(it) }
    }

    private fun decodeLine(line: String): ServerConfig? = runCatching {
        val dec = { v: String -> String(Base64.getUrlDecoder().decode(v), Charsets.UTF_8) }
        val parts = line.split("|")
        if (parts.size < 9) null else ServerConfig(
            id = dec(parts[0]),
            name = dec(parts[1]),
            type = dec(parts[2]),
            host = dec(parts[3]),
            port = dec(parts[4]).toIntOrNull() ?: 21,
            user = dec(parts[5]),
            password = dec(parts[6]),
            path = dec(parts[7]),
            allowSelfSigned = dec(parts[8]).toBoolean()
        )
    }.getOrNull()
}
