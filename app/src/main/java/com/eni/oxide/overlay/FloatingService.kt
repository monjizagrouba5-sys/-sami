package com.eni.oxide.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log

class FloatingService : Service() {

    companion object {
        private const val TAG = "OxideFloatingService"
        private const val CHANNEL_ID = "oxide_overlay_channel"
        private const val NOTIFICATION_ID = 1001
    }

    private var overlayManager: OverlayManager? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Log.e(TAG, "Missing SYSTEM_ALERT_WINDOW permission; stopping service")
            stopSelf()
            return
        }

        try {
            overlayManager = OverlayManager(this) {
                stopSelf()
            }.also { it.showAll() }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to initialize OverlayManager", t)
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        overlayManager?.showAll()
        return START_STICKY
    }

    override fun onDestroy() {
        overlayManager?.destroyAll()
        overlayManager = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Oxide Overlay Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Persistent foreground channel for Oxide Mod Menu"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        return builder
            .setContentTitle("Oxide Overlay")
            .setContentText("الخدمة العائمة قيد التشغيل")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()
    }
}
