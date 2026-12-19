package com.lanbox.fileshare.fsserver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lanbox.fileshare.MainActivity
import com.lanbox.fileshare.R
import com.lanbox.fileshare.data.SharePrefs
import java.io.File

/** 前台服务承载内置 FTP/FTPS 服务器，防止被系统回收 */
class FtpServerService : Service() {

    private var server: FtpServer? = null
    private var web: com.lanbox.fileshare.net.WebServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    /** 共享期间不让 CPU 和 WiFi 休眠：手机锁屏 / 切后台后电脑依然能连上 */
    private fun acquireLocks() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lanbox:ftpServer").apply {
                    setReferenceCounted(false)
                    acquire(12 * 60 * 60 * 1000L)
                }
            }
        }
        runCatching {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "lanbox:ftpWifi").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    private fun releaseLocks() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wifiLock = null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            server?.stop()
            server = null
            web?.stop()
            web = null
            serverRef = null
            webRef = null
            runningInfo = null
            com.lanbox.fileshare.net.Discovery.stopBeacon()
            releaseLocks()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val setup = SharePrefs(this).load()
        val port = setup.port
        val webPort = setup.webPort
        val tls = setup.tls
        val rootDir = if (setup.root.isBlank()) {
            FtpServer.defaultRoot(getExternalFilesDir(null) ?: filesDir)
        } else {
            File(setup.root).also { it.mkdirs() }
        }
        val accounts = setup.accounts
        val userPerms = accounts.associate { it.user to it.effective }

        server?.stop()
        val created = FtpServer(
            rootDir, port, accounts.map { it.user to it.password }, tls,
            userPerms = userPerms, perms = setup.perms, speedKBps = setup.speedKBps
        )
        server = created
        serverRef = created
        created.also {
            try {
                it.start()
            } catch (e: Exception) {
                runningInfo = null
                releaseLocks()
                stopSelf()
                return START_NOT_STICKY
            }
        }

        // 网页共享：手机连热点后用浏览器直接访问，不需要装 App
        web?.stop()
        val createdWeb = runCatching {
            com.lanbox.fileshare.net.WebServer(
                rootDir, webPort, accounts, setup.perms, setup.speedKBps
            ).also { it.start() }
        }.getOrNull()
        web = createdWeb
        webRef = createdWeb

        acquireLocks()
        val ip = FtpServer.localAddress()
        runningInfo = RunningInfo(ip, port, tls, rootDir.absolutePath, accounts.map { it.user }, webPort, createdWeb != null)
        startForeground(
            NOTIFICATION_ID,
            buildNotification(ip, port, tls, accounts.map { it.user }, webPort)
        )
        // 广播自己，让同一局域网（含热点）里的另一端能在「附近设备」里看到
        runCatching {
            com.lanbox.fileshare.net.Discovery.startBeacon(
                "${android.os.Build.MODEL}", port, webPort, tls
            )
        }
        return START_STICKY
    }

    override fun onDestroy() {
        server?.stop()
        server = null
        web?.stop()
        web = null
        serverRef = null
        webRef = null
        runningInfo = null
        runCatching { com.lanbox.fileshare.net.Discovery.stopBeacon() }
        releaseLocks()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(
        ip: String,
        port: Int,
        tls: Boolean,
        users: List<String>,
        webPort: Int
    ): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("${if (tls) "FTPS" else "FTP"} 与网页共享运行中")
            .setContentText("${if (tls) "ftps" else "ftp"}://$ip:$port · 网页 http://$ip:$webPort")
            .setSmallIcon(R.drawable.ic_launcher)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pending)
            .build()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "文件共享服务", NotificationManager.IMPORTANCE_LOW)
        )
    }

    data class RunningInfo(
        val ip: String,
        val port: Int,
        val tls: Boolean,
        val root: String,
        val users: List<String>,
        val webPort: Int = 8080,
        val webRunning: Boolean = false
    )

    companion object {
        const val CHANNEL_ID = "lanbox_ftp"
        const val NOTIFICATION_ID = 2001
        const val ACTION_STOP = "com.lanbox.fileshare.STOP_FTP"

        /** Compose 可观察：启动/停止后界面自动刷新，不用来回切页面 */
        var runningInfo: RunningInfo? by mutableStateOf(null)
            private set

        /** 供界面查询在线连接（服务端内部维护的会话列表） */
        var serverRef: FtpServer? = null
            private set

        /** 网页共享服务实例，供界面看在线浏览器 */
        var webRef: com.lanbox.fileshare.net.WebServer? = null
            private set

        fun start(context: Context) {
            val intent = Intent(context, FtpServerService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, FtpServerService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
            runningInfo = null
        }
    }
}
