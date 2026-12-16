package com.lanbox.fileshare.data

import android.content.Context

/** 普通偏好设置（非敏感）：下载保存目录等 */
object Settings {
    private const val PREFS = "settings"
    private const val KEY_DOWNLOAD_DIR = "download_dir"

    fun downloadDir(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_DOWNLOAD_DIR, null)

    fun setDownloadDir(context: Context, path: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .apply { if (path.isNullOrBlank()) remove(KEY_DOWNLOAD_DIR) else putString(KEY_DOWNLOAD_DIR, path) }
            .apply()
    }
}