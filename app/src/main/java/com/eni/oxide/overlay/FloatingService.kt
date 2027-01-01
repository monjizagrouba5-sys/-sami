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
import android.util.Log

class FloatingService : Service() {

    companion object {
        private const val TAG = "OxideFloatingService"
        private const val CHANNEL_ID = "oxide_overlay_channel"
        private const val NOTIFICATION_ID = 1001
    }

    private var overlayManager: OverlayManager? = null
    private var foregroundStarted = false
    private var permanentlyFailed = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        foregroundStarted = startForegroundSafe()

        if (!foregroundStarted) {
            Log.e(TAG, "Failed to enter foreground; stopping service")
            permanentlyFailed = true
            stopSelf()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Log.e(TAG, "Missing SYSTEM_ALERT_WINDOW permission; stopping service")
            permanentlyFailed = true
            stopSelf()
            return
        }

        try {
            overlayManager = OverlayManager(this) {
                stopSelf()
            }.also { it.showAll() }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to initialize OverlayManager", t)
            permanentlyFailed = true
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (permanentlyFailed) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            permanentlyFailed = true
            stopSelf()
            return START_NOT_STICKY
        }

        if (!foregroundStarted) {
            foregroundStarted = startForegroundSafe()
            if (!foregroundStarted) {
                permanentlyFailed = true
                stopSelf()
                return START_NOT_STICKY
            }
        }

        if (overlayManager == null) {
            try {
                overlayManager = OverlayManager(this) {
                    stopSelf()
                }.also { it.showAll() }
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to create OverlayManager in onStartCommand", t)
                permanentlyFailed = true
                stopSelf()
                return START_NOT_STICKY
            }
        } else {
            try {
                overlayManager?.showAll()
            } catch (t: Throwable) {
                Log.e(TAG, "Failed in showAll()", t)
            }
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        try {
            overlayManager?.destroyAll()
        } catch (t: Throwable) {
            Log.e(TAG, "Error destroying OverlayManager", t)
        } finally {
            overlayManager = null
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } catch (_: Throwable) {
            }
        }
        foregroundStarted = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundSafe(): Boolean {
        return try {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (t: Throwable) {
            Log.e(TAG, "startForeground failed", t)
            false
        }
    }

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
