package com.lanbox.fileshare.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject

data class ShareAccount(val user: String, val password: String)

data class ShareSetup(
    val port: Int = 2121,
    val tls: Boolean = true,
    val root: String = "",
    val accounts: List<ShareAccount> = listOf(ShareAccount("lanbox", ""))
)

/** 本机共享配置（端口 / 加密开关 / 共享目录 / 多账号），AES-256 加密保存 */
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
                ShareAccount(a.optString("user"), a.optString("password"))
            }
            ShareSetup(
                port = o.optInt("port", 2121),
                tls = o.optBoolean("tls", true),
                root = o.optString("root"),
                accounts = accounts.ifEmpty { listOf(ShareAccount("lanbox", "")) }
            )
        }.getOrDefault(ShareSetup())
    }

    fun save(cfg: ShareSetup) {
        val o = JSONObject().apply {
            put("port", cfg.port)
            put("tls", cfg.tls)
            put("root", cfg.root)
            put("accounts", JSONArray().apply {
                cfg.accounts.forEach {
                    put(JSONObject().apply { put("user", it.user); put("password", it.password) })
                }
            })
        }
        prefs.edit().putString(KEY, o.toString()).apply()
    }

    companion object {
        private const val KEY = "share_setup"
    }
}
