package com.lanbox.win.data

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class ShareUser(
    val user: String,
    val password: String,
    /** admin 拥有全部权限；user 默认只有下载，其余到服务端改 */
    val role: String = Perms.ROLE_USER,
    val perm: UserPerm = UserPerm.GUEST
) {
    val isAdmin: Boolean get() = role == Perms.ROLE_ADMIN
    /** 实际生效的权限：管理员全开 */
    val effective: UserPerm get() = if (isAdmin) UserPerm.ADMIN else perm
    val readOnly: Boolean get() = !effective.upload && !effective.delete && !effective.modify
}

data class ShareConfig(
    val port: Int = 2121,
    /** 浏览器直连的网页端口 */
    val webPort: Int = 8080,
    val tls: Boolean = true,
    val root: String = "",
    val users: List<ShareUser> = listOf(ShareUser("lanbox", "")),
    /** 限速 KB/s，0 表示不限 */
    val speedKBps: Int = 0,
    /** 目录权限规则，FTP 与网页共享共用 */
    val perms: List<DirPerm> = emptyList(),
    /** 开机自动启动本程序，并同时把共享服务拉起来 */
    val autoStart: Boolean = false,
    /** 允许公网地址访问（DMZ / 端口映射时需要打开） */
    val allowPublic: Boolean = false,
    /** 公网直链的监听端口：单文件 / 单文件夹分享用，与共享端口分开 */
    val linkPort: Int = 9334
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
        val users = cfg.users.joinToString(",") {
            listOf(
                enc(it.user), enc(it.password), it.role,
                if (it.effective.download) "1" else "0",
                if (it.effective.upload) "1" else "0",
                if (it.effective.delete) "1" else "0",
                if (it.effective.modify) "1" else "0"
            ).joinToString(":")
        }
        val perms = cfg.perms.joinToString(",") {
            listOf(
                enc(it.path),
                if (it.download) "1" else "0",
                if (it.upload) "1" else "0",
                if (it.delete) "1" else "0",
                if (it.modify) "1" else "0"
            ).joinToString(":")
        }
        return listOf(
            cfg.port.toString(), cfg.tls.toString(), enc(cfg.root), users,
            cfg.autoStart.toString(), cfg.allowPublic.toString(),
            cfg.webPort.toString(), cfg.speedKBps.toString(), perms,
            cfg.linkPort.toString()
        ).joinToString("|")
    }

    private fun decode(plain: String): ShareConfig = runCatching {
        val dec = { v: String -> String(Base64.getUrlDecoder().decode(v), Charsets.UTF_8) }
        val parts = plain.split("|")
        if (parts.size < 4) return ShareConfig()
        val users = parts[3].split(",").filter { it.isNotBlank() }.mapNotNull {
            val kv = it.split(":")
            if (kv.size < 2) return@mapNotNull null
            // 老格式第 3 段是「只读 0/1」，新格式是角色名 + 四位权限
            val legacyReadOnly = kv.getOrNull(2) == "1" || kv.getOrNull(2) == "0"
            if (legacyReadOnly || kv.size < 3) {
                val ro = kv.getOrNull(2) == "1"
                // 老配置里「非只读」等价于管理员，升级后别把人锁在外面
                ShareUser(
                    dec(kv[0]), dec(kv[1]),
                    if (ro) Perms.ROLE_USER else Perms.ROLE_ADMIN,
                    if (ro) UserPerm.GUEST else UserPerm.ADMIN
                )
            } else {
                ShareUser(
                    user = dec(kv[0]),
                    password = dec(kv[1]),
                    role = if (kv[2] == Perms.ROLE_ADMIN) Perms.ROLE_ADMIN else Perms.ROLE_USER,
                    perm = UserPerm(
                        download = kv.getOrNull(3) != "0",
                        upload = kv.getOrNull(4) == "1",
                        delete = kv.getOrNull(5) == "1",
                        modify = kv.getOrNull(6) == "1"
                    )
                )
            }
        }
        val perms = (parts.getOrNull(8) ?: "").split(",").filter { it.isNotBlank() }.mapNotNull {
            val f = it.split(":")
            if (f.size < 5) null else DirPerm(
                path = dec(f[0]),
                download = f[1] == "1",
                upload = f[2] == "1",
                delete = f[3] == "1",
                modify = f[4] == "1"
            )
        }
        ShareConfig(
            autoStart = parts.getOrNull(4)?.toBooleanStrictOrNull() ?: false,
            allowPublic = parts.getOrNull(5)?.toBooleanStrictOrNull() ?: false,
            port = parts[0].toIntOrNull() ?: 2121,
            tls = parts[1].toBoolean(),
            root = dec(parts[2]),
            users = users.ifEmpty { listOf(ShareUser("lanbox", "", Perms.ROLE_ADMIN, UserPerm.ADMIN)) },
            webPort = parts.getOrNull(6)?.toIntOrNull() ?: 8080,
            speedKBps = parts.getOrNull(7)?.toIntOrNull() ?: 0,
            perms = perms,
            linkPort = parts.getOrNull(9)?.toIntOrNull() ?: 9334
        )
    }.getOrDefault(ShareConfig())
}
