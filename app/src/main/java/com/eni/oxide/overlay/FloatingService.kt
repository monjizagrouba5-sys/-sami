package com.eni.oxide.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings

class FloatingService : Service() {

    companion object {
        const val ACTION_STOP = "com.eni.oxide.overlay.ACTION_STOP"
        const val ACTION_SHOW_MENU = "com.eni.oxide.overlay.ACTION_SHOW_MENU"
        private const val CHANNEL_ID = "oxide_overlay_channel"
        private const val NOTIFICATION_ID = 1001
    }

    private var overlayManager: OverlayManager? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundSafe()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopServiceNow()
            return
        }

        overlayManager = OverlayManager(this) { stopServiceNow() }
        overlayManager?.showAll()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopServiceNow()
                return START_NOT_STICKY
            }
            ACTION_SHOW_MENU -> {
                OverlayStateStore.menuVisible = true
                overlayManager?.showAll()
            }
            else -> {
                overlayManager?.showAll()
            }
        }
        return START_STICKY
    }

    private fun stopServiceNow() {
        overlayManager?.destroyAll()
        overlayManager = null

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Throwable) {
        }
        stopSelf()
    }

    private fun startForegroundSafe() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Oxide Overlay Service",
                NotificationManager.IMPORTANCE_LOW
            )
            manager?.createNotificationChannel(channel)
        }

        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Oxide Mod Menu")
                .setContentText("الخدمة العائمة نشطة")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Oxide Mod Menu")
                .setContentText("الخدمة العائمة نشطة")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .build()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onDestroy() {
        overlayManager?.destroyAll()
        overlayManager = null
        super.onDestroy()
    }
}
