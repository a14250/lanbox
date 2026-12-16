package com.lanbox.win.data

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class ShareUser(val user: String, val password: String)

data class ShareConfig(
    val port: Int = 2121,
    val tls: Boolean = true,
    val root: String = "",
    val users: List<ShareUser> = listOf(ShareUser("lanbox", "")),
    /** 开机自动启动本程序，并同时把共享服务拉起来 */
    val autoStart: Boolean = false,
    /** 允许公网地址访问（DMZ / 端口映射时需要打开） */
    val allowPublic: Boolean = false
)

/**
 * 本机共享配置：AES-256/GCM 加密，落在 %APPDATA%\LanBox\share.dat。
 * 账号密码只存在密文里，界面上默认打码显示。
 */
object ShareStore {

    private val baseDir: Path = run {
        val appData = System.getenv("APPDATA")
        val dir = if (appData != null) Paths.get(appData, "LanBox") else Paths.get(System.getProperty("user.home"), ".lanbox")
        Files.createDirectories(dir)
        dir
    }

    private val dataFile: Path = baseDir.resolve("share.dat")
    private val keyFile: Path = baseDir.resolve(".key")

    private fun key(): SecretKeySpec {
        if (!Files.exists(keyFile)) {
            val raw = ByteArray(32)
            SecureRandom().nextBytes(raw)
            Files.write(keyFile, Base64.getEncoder().encode(raw))
        }
        return SecretKeySpec(Base64.getDecoder().decode(String(Files.readAllBytes(keyFile)).trim()), "AES")
    }

    fun load(): ShareConfig {
        if (!Files.exists(dataFile)) return ShareConfig()
        return runCatching {
            val bytes = Files.readAllBytes(dataFile)
            if (bytes.size < 12) return ShareConfig()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            val plain = String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
            decode(plain)
        }.getOrDefault(ShareConfig())
    }

    fun save(cfg: ShareConfig) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        cipher.init(Cipher.ENCRYPT_MODE, key(), GCMParameterSpec(128, iv))
        Files.write(dataFile, iv + cipher.doFinal(encode(cfg).toByteArray(Charsets.UTF_8)))
    }

    private fun encode(cfg: ShareConfig): String {
        val enc = { v: String -> Base64.getUrlEncoder().encodeToString(v.toByteArray(Charsets.UTF_8)) }
        val users = cfg.users.joinToString(",") { enc(it.user) + ":" + enc(it.password) }
        return listOf(
            cfg.port.toString(), cfg.tls.toString(), enc(cfg.root), users,
            cfg.autoStart.toString(), cfg.allowPublic.toString()
        ).joinToString("|")
    }

    private fun decode(plain: String): ShareConfig = runCatching {
        val dec = { v: String -> String(Base64.getUrlDecoder().decode(v), Charsets.UTF_8) }
        val parts = plain.split("|")
        if (parts.size < 4) return ShareConfig()
        val users = parts[3].split(",").filter { it.isNotBlank() }.mapNotNull {
            val kv = it.split(":")
            if (kv.size < 2) null else ShareUser(dec(kv[0]), dec(kv[1]))
        }
        ShareConfig(
            autoStart = parts.getOrNull(4)?.toBooleanStrictOrNull() ?: false,
            allowPublic = parts.getOrNull(5)?.toBooleanStrictOrNull() ?: false,
            port = parts[0].toIntOrNull() ?: 2121,
            tls = parts[1].toBoolean(),
            root = dec(parts[2]),
            users = users.ifEmpty { listOf(ShareUser("lanbox", "")) }
        )
    }.getOrDefault(ShareConfig())
}
