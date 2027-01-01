package com.eni.oxide.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class FloatingService : Service(), SurfaceHolder.Callback {

    companion object {
        const val ACTION_STOP = "com.eni.oxide.overlay.ACTION_STOP"
        private const val CHANNEL_ID = "oxide_overlay_channel"
        private const val NOTIFICATION_ID = 1001
    }

    private var windowManager: WindowManager? = null
    private var badgeView: View? = null
    private var menuView: View? = null
    private var menuOpen = false
    private var nativeReady = false

    private external fun nativeInit(surface: android.view.Surface, density: Float): Boolean
    private external fun nativeResize(width: Int, height: Int)
    private external fun nativeRender()
    private external fun nativeShutdown()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundSafe()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopServiceNow()
            return
        }

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        showBadge()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopServiceNow()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun stopServiceNow() {
        removeMenuViewSafe()
        removeBadgeViewSafe()
        shutdownNativeSafe()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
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
                .setContentText("النافذة العائمة قيد التشغيل")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Oxide Mod Menu")
                .setContentText("النافذة العائمة قيد التشغيل")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .build()
        }

        startForeground(NOTIFICATION_ID, notification)
    }

    private fun overlayLayoutType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun showBadge() {
        if (badgeView != null) return

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayLayoutType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 60
            y = 240
        }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#E6141820"))
            setPadding(36, 22, 36, 22)
        }

        val title = TextView(this).apply {
            text = "OXIDE"
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(0, 0, 28, 0)
            setOnClickListener { toggleMenu() }
        }

        val closeBtn = TextView(this).apply {
            text = "×"
            setTextColor(Color.parseColor("#FF6B6B"))
            textSize = 18f
            setOnClickListener { stopServiceNow() }
        }

        box.addView(title)
        box.addView(closeBtn)

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f

        box.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchX).toInt()
                    params.y = initialY + (event.rawY - touchY).toInt()
                    try {
                        windowManager?.updateView
