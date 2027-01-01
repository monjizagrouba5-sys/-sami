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

        init {
            System.loadLibrary("oxide_overlay")
        }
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
        var moved = false

        box.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (kotlin.math.abs(dx) > 8 || kotlin.math.abs(dy) > 8) {
                        moved = true
                    }
                    params.x = initialX + dx
                    params.y = initialY + dy
                    try {
                        windowManager?.updateViewLayout(box, params)
                    } catch (_: Throwable) {
                    }
                    true
                }
                MotionEvent.ACTION_UP -> moved
                else -> false
            }
        }

        badgeView = box
        windowManager?.addView(box, params)
    }

    private fun toggleMenu() {
        if (menuOpen) {
            removeMenuViewSafe()
            menuOpen = false
        } else {
            showImGuiMenu()
            menuOpen = true
        }
    }

    private fun showImGuiMenu() {
        if (menuView != null) return

        val metrics = resources.displayMetrics
        val width = (metrics.widthPixels * 0.88f).toInt()
        val height = (metrics.heightPixels * 0.55f).toInt()

        val params = WindowManager.LayoutParams(
            width,
            height,
            overlayLayoutType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F010141C"))
            setPadding(20, 20, 20, 20)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 12)
        }

        val label = TextView(this).apply {
            text = "Oxide Mod Menu (Vulkan + ImGui)"
            setTextColor(Color.WHITE)
            textSize = 15f
        }

        val hideBtn = Button(this).apply {
            text = "إخفاء"
            setOnClickListener {
                removeMenuViewSafe()
                menuOpen = false
            }
        }

        header.addView(label)
        header.addView(hideBtn)

        val surfaceView = SurfaceView(this).apply {
            holder.setFormat(PixelFormat.TRANSLUCENT)
            holder.addCallback(this@FloatingService)
        }

        container.addView(header)
        container.addView(
            surfaceView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        menuView = container
        windowManager?.addView(container, params)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (!holder.surface.isValid) return
        val density = resources.displayMetrics.density
        try {
            nativeReady = nativeInit(holder.surface, density)
            if (nativeReady) {
                nativeRender()
            }
        } catch (_: Throwable) {
            nativeReady = false
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (!nativeReady || width <= 0 || height <= 0) return
        try {
            nativeResize(width, height)
            nativeRender()
        } catch (_: Throwable) {
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        shutdownNativeSafe()
    }

    private fun shutdownNativeSafe() {
        if (!nativeReady) return
        try {
            nativeShutdown()
        } catch (_: Throwable) {
        } finally {
            nativeReady = false
        }
    }

    private fun removeMenuViewSafe() {
        menuView?.let { view ->
            try {
                if (view.isAttachedToWindow) {
                    windowManager?.removeViewImmediate(view)
                } else {
                    windowManager?.removeView(view)
                }
            } catch (_: Throwable) {
            }
        }
        menuView = null
    }

    private fun removeBadgeViewSafe() {
        badgeView?.let { view ->
            try {
                if (view.isAttachedToWindow) {
                    windowManager?.removeViewImmediate(view)
                } else {
                    windowManager?.removeView(view)
                }
            } catch (_: Throwable) {
            }
        }
        badgeView = null
    }

    override fun onDestroy() {
        removeMenuViewSafe()
        removeBadgeViewSafe()
        shutdownNativeSafe()
        super.onDestroy()
    }
}
