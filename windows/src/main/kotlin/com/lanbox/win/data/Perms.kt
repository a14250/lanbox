package com.lanbox.win.data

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

/** 单个账号能做什么。管理员恒定四项全开；普通账号默认只有下载。 */
data class UserPerm(
    val download: Boolean = true,
    val upload: Boolean = false,
    val delete: Boolean = false,
    val modify: Boolean = false
) {
    fun with(action: String, value: Boolean): UserPerm = when (action) {
        "download" -> copy(download = value)
        "upload" -> copy(upload = value)
        "delete" -> copy(delete = value)
        "modify" -> copy(modify = value)
        else -> this
    }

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

object Perms {
    const val ROLE_ADMIN = "admin"
    const val ROLE_USER = "user"

    fun norm(p: String): String = p.trim().trim('/', '\\')

    fun rule(perms: List<DirPerm>, rel: String): DirPerm? {
        val target = norm(rel)
        return perms
            .filter {
                val base = norm(it.path)
                base.isEmpty() || target == base || target.startsWith("$base/")
            }
            .maxByOrNull { norm(it.path).length }
    }

    /** 目录规则允许（没配规则等于全开） */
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

    /** 账号权限 + 目录权限同时满足才放行 */
    fun can(perm: UserPerm, dirs: List<DirPerm>, rel: String, action: String): Boolean =
        perm.allowed(action) && allows(dirs, rel, action)
}
