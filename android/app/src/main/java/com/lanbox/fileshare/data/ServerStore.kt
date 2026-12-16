package com.lanbox.fileshare.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject

data class ServerConfig(
    val id: String,
    val name: String,
    val type: String,          // ftp / ftps / smb
    val host: String,
    val port: Int,
    val user: String,
    val password: String,
    val path: String = "",     // FTP 起始目录 / SMB 共享名+子目录
    val allowSelfSigned: Boolean = true,
    val readOnly: Boolean = false
) {
    val typeLabel: String
        get() = when (type) {
            "ftps" -> "FTPS 加密"
            "smb" -> "SMB 共享"
            else -> "FTP"
        }

    val defaultPort: Int
        get() = when (type) {
            "smb" -> 445
            "ftps" -> 21
            else -> 21
        }

    /** 地址展示：host:port */
    val address: String get() = "$host:$port"
}

/** 用 EncryptedSharedPreferences（AES-256 + Android Keystore 保护的密钥）保存连接信息 */
class ServerStore(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        "servers_secure",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun list(): List<ServerConfig> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ServerConfig(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    type = o.optString("type", "ftp"),
                    host = o.optString("host"),
                    port = o.optInt("port", 21),
                    user = o.optString("user"),
                    password = o.optString("password"),
                    path = o.optString("path", ""),
                    allowSelfSigned = o.optBoolean("allowSelfSigned", true),
                    readOnly = o.optBoolean("readOnly", false)
                )
            }
        }.getOrDefault(emptyList())
    }

    fun save(servers: List<ServerConfig>) {
        val arr = JSONArray()
        servers.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("type", s.type)
                put("host", s.host)
                put("port", s.port)
                put("user", s.user)
                put("password", s.password)
                put("path", s.path)
                put("allowSelfSigned", s.allowSelfSigned)
                put("readOnly", s.readOnly)
            })
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    fun add(server: ServerConfig) {
        save(list() + server)
    }

    /** 修改：按 id 覆盖原记录 */
    fun update(server: ServerConfig) {
        save(list().map { if (it.id == server.id) server else it })
    }

    fun remove(id: String) {
        save(list().filterNot { it.id == id })
    }

    companion object {
        private const val KEY = "servers"
    }
}
