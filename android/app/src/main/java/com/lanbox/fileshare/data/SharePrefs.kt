package com.lanbox.fileshare.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject

/** 单个账号能做什么。管理员恒定四项全开；普通账号默认只有下载。 */
data class UserPerm(
    val download: Boolean = true,
    val upload: Boolean = false,
    val delete: Boolean = false,
    val modify: Boolean = false
) {
    fun allowed(action: String): Boolean = when (action) {
        "download", "list", "read" -> download
        "upload", "mkdir" -> upload
        "delete" -> delete
        "modify", "rename" -> modify
        else -> true
    }

    companion object {
        val ADMIN = UserPerm(true, true, true, true)
        val GUEST = UserPerm(true, false, false, false)
    }
}

/**
 * 共享账号。管理员拥有全部权限；普通账号默认只有下载，
 * 其余权限在「我的共享 → 账号 → 权限」里逐项打开。
 */
data class ShareAccount(
    val user: String,
    val password: String,
    val role: String = Perms.ROLE_USER,
    val perm: UserPerm = UserPerm.GUEST
) {
    val isAdmin: Boolean get() = role == Perms.ROLE_ADMIN
    val effective: UserPerm get() = if (isAdmin) UserPerm.ADMIN else perm
    /** 兼容老调用：不能写、不能删、不能改名就算只读 */
    val readOnly: Boolean get() = !effective.upload && !effective.delete && !effective.modify
}

/**
 * 一条目录权限规则。path 是相对共享根目录的路径，"" 表示根目录。
 * 规则按最长前缀命中，未命中的路径默认全开。
 */
data class DirPerm(
    val path: String = "",
    val download: Boolean = true,
    val upload: Boolean = true,
    val delete: Boolean = true,
    val modify: Boolean = true
)

object Perms {
    const val ROLE_ADMIN = "admin"
    const val ROLE_USER = "user"

    fun norm(p: String): String = p.trim().trim('/')

    /** 找出覆盖该相对路径的最长规则 */
    fun rule(perms: List<DirPerm>, rel: String): DirPerm? {
        val target = norm(rel)
        return perms
            .filter {
                val base = norm(it.path)
                base.isEmpty() || target == base || target.startsWith("$base/")
            }
            .maxByOrNull { norm(it.path).length }
    }

    /** 账号权限 + 目录权限同时满足才放行 */
    fun can(perm: UserPerm, dirs: List<DirPerm>, rel: String, action: String): Boolean =
        perm.allowed(action) && allows(dirs, rel, action)

    fun allows(perms: List<DirPerm>, rel: String, action: String): Boolean {
        val r = rule(perms, rel) ?: return true
        return when (action) {
            "download", "list", "read" -> r.download
            "upload", "mkdir" -> r.upload
            "delete" -> r.delete
            "modify", "rename" -> r.modify
            else -> true
        }
    }
}

data class ShareSetup(
    val port: Int = 2121,
    val webPort: Int = 8080,
    val tls: Boolean = true,
    val root: String = "",
    val accounts: List<ShareAccount> = listOf(ShareAccount("lanbox", "", Perms.ROLE_ADMIN, UserPerm.ADMIN)),
    /** 全局限速，单位 KB/s，0 表示不限 */
    val speedKBps: Int = 0,
    val perms: List<DirPerm> = emptyList()
)

/** 本机共享配置（FTP 端口 / 网页端口 / 加密开关 / 共享目录 / 多账号 / 目录权限 / 限速），AES-256 加密保存 */
class SharePrefs(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        "share_secure",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun load(): ShareSetup {
        val raw = prefs.getString(KEY, null) ?: return ShareSetup()
        return runCatching {
            val o = JSONObject(raw)
            val arr = o.optJSONArray("accounts") ?: JSONArray()
            val accounts = (0 until arr.length()).mapNotNull { i ->
                val a = arr.optJSONObject(i) ?: return@mapNotNull null
                // 老版本只有 readOnly 布尔：非只读按管理员处理，别把人锁在外面
                if (a.has("role")) {
                    ShareAccount(
                        a.optString("user"),
                        a.optString("password"),
                        if (a.optString("role") == Perms.ROLE_ADMIN) Perms.ROLE_ADMIN else Perms.ROLE_USER,
                        UserPerm(
                            download = a.optBoolean("download", true),
                            upload = a.optBoolean("upload", false),
                            delete = a.optBoolean("delete", false),
                            modify = a.optBoolean("modify", false)
                        )
                    )
                } else {
                    val ro = a.optBoolean("readOnly", false)
                    ShareAccount(
                        a.optString("user"),
                        a.optString("password"),
                        if (ro) Perms.ROLE_USER else Perms.ROLE_ADMIN,
                        if (ro) UserPerm.GUEST else UserPerm.ADMIN
                    )
                }
            }
            val pArr = o.optJSONArray("perms") ?: JSONArray()
            val perms = (0 until pArr.length()).mapNotNull { i ->
                val p = pArr.optJSONObject(i) ?: return@mapNotNull null
                DirPerm(
                    path = p.optString("path"),
                    download = p.optBoolean("download", true),
                    upload = p.optBoolean("upload", true),
                    delete = p.optBoolean("delete", true),
                    modify = p.optBoolean("modify", true)
                )
            }
            ShareSetup(
                port = o.optInt("port", 2121),
                webPort = o.optInt("webPort", 8080),
                tls = o.optBoolean("tls", true),
                root = o.optString("root"),
                accounts = accounts.ifEmpty { listOf(ShareAccount("lanbox", "", Perms.ROLE_ADMIN, UserPerm.ADMIN)) },
                speedKBps = o.optInt("speedKBps", 0),
                perms = perms
            )
        }.getOrDefault(ShareSetup())
    }

    fun save(cfg: ShareSetup) {
        val o = JSONObject().apply {
            put("port", cfg.port)
            put("webPort", cfg.webPort)
            put("tls", cfg.tls)
            put("root", cfg.root)
            put("speedKBps", cfg.speedKBps)
            put("accounts", JSONArray().apply {
                cfg.accounts.forEach {
                    put(JSONObject().apply {
                        put("user", it.user)
                        put("password", it.password)
                        put("role", it.role)
                        put("readOnly", it.readOnly)
                        put("download", it.effective.download)
                        put("upload", it.effective.upload)
                        put("delete", it.effective.delete)
                        put("modify", it.effective.modify)
                    })
                }
            })
            put("perms", JSONArray().apply {
                cfg.perms.forEach {
                    put(JSONObject().apply {
                        put("path", it.path)
                        put("download", it.download)
                        put("upload", it.upload)
                        put("delete", it.delete)
                        put("modify", it.modify)
                    })
                }
            })
        }
        prefs.edit().putString(KEY, o.toString()).apply()
    }

    companion object {
        private const val KEY = "share_setup"
    }
}
