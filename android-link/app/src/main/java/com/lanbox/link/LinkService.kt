package com.lanbox.link

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager

/**
 * 前台服务：直链服务跑在它里面，锁屏 / 切后台也能继续接请求（Android 会回收纯后台进程）。
 * 通知栏常驻一条「直链运行中」，点它回到界面。
 */
class LinkService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        LinkHub.init(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFY_ID, buildNotification())
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (wakeLock == null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lanbox:link").apply {
                setReferenceCounted(false)
                runCatching { acquire(12 * 60 * 60 * 1000L) }
            }
        }
        if (intent?.action == ACTION_STOP) {
            LinkHub.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        Thread {
            LinkHub.ensureStarted()
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            mgr.notify(NOTIFY_ID, buildNotification())
        }.start()
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { wakeLock?.release() }
        wakeLock = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(): Notification {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (mgr.getNotificationChannel(CHANNEL) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(CHANNEL, "直链服务", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "保持公网直链持续可访问"
                    setShowBadge(false)
                }
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, LinkService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = if (LinkHub.running) {
            val n = LinkHub.items().count { it.alive }
            "端口 ${LinkHub.port} · 有效直链 $n 条"
        } else {
            "端口 ${LinkHub.port} · 正在启动…"
        }
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("直链盒子运行中")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_link)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "停止", stop).build())
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "lanbox_link"
        private const val NOTIFY_ID = 1201
        const val ACTION_STOP = "com.lanbox.link.STOP"

        fun start(ctx: Context) {
            val i = Intent(ctx, LinkService::class.java)
            ctx.startForegroundService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, LinkService::class.java))
        }
    }
}
