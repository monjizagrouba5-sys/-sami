package com.eni.oxide.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

class FloatingService : Service(), SurfaceHolder.Callback {

    companion object {
        const val ACTION_STOP = "com.eni.oxide.overlay.ACTION_STOP"
        private const val CHANNEL_ID = "oxide_overlay_channel"
        private const val NOTIFICATION_ID = 1001
        private const val TAG = "OxideOverlay"

        init {
            try {
                System.loadLibrary("oxide_overlay")
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to load oxide_overlay", t)
            }
        }
    }

    private var windowManager: WindowManager? = null
    private var badgeView: View? = null
    private var menuView: View? = null
    private var menuOpen = false
    private var nativeReady = false
    private var isStopping = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private val renderRunnable = object : Runnable {
        override fun run() {
            if (isStopping || !menuOpen || !nativeReady) return
            try {
                nativeRender()
            } catch (t: Throwable) {
                Log.e(TAG, "nativeRender loop error", t)
            }
            mainHandler.postDelayed(this, 33L)
        }
    }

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
        if (badgeView == null && !isStopping) {
            showBadge()
        }
        return START_STICKY
    }

    private fun stopServiceNow() {
        isStopping = true
        mainHandler.removeCallbacks(renderRunnable)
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
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#EE141820"))
            setPadding(40, 24, 36, 24)
        }

        val title = TextView(this).apply {
            text = "OXIDE ▲"
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(0, 0, 32, 0)
            setOnClickListener { toggleMenu() }
        }

        val closeBtn = TextView(this).apply {
            text = "×"
            setTextColor(Color.parseColor("#FF6B6B"))
            textSize = 20f
            setPadding(8, 0, 0, 0)
            setOnClickListener { stopServiceNow() }
        }

        box.addView(title)
        box.addView(closeBtn)

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var dragged = false

        box.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    dragged = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (kotlin.math.abs(dx) > 10 || kotlin.math.abs(dy) > 10) {
                        dragged = true
                    }
                    params.x = initialX + dx
                    params.y = initialY + dy
                    try {
                        windowManager?.updateViewLayout(box, params)
                    } catch (_: Throwable) {
                    }
                    dragged
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) {
                        toggleMenu()
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }

        badgeView = box
        try {
            windowManager?.addView(box, params)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to add badgeView", t)
            badgeView = null
        }
    }

    private fun toggleMenu() {
        if (menuOpen) {
            closeMenu()
        } else {
            openMenu()
        }
    }

    private fun openMenu() {
        if (menuView != null) return

        val metrics = resources.displayMetrics
        val width = (metrics.widthPixels * 0.88f).toInt().coerceAtLeast(320)
        val height = (metrics.heightPixels * 0.58f).toInt().coerceAtLeast(420)

        val params = WindowManager.LayoutParams(
            width,
            height,
            overlayLayoutType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F510141C"))
            setPadding(28, 28, 28, 28)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val label = TextView(this).apply {
            text = "Oxide Mod Menu"
            setTextColor(Color.WHITE)
            textSize = 18f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val hideBtn = Button(this).apply {
            text = "إخفاء"
            setOnClickListener { closeMenu() }
        }

        header.addView(label)
        header.addView(hideBtn)

        val nativeStatus = TextView(this).apply {
            text = "Vulkan/ImGui: جاري التهيئة..."
            setTextColor(Color.parseColor("#90CAF9"))
            textSize = 13f
            setPadding(0, 12, 0, 12)
        }

        val espSwitch = Switch(this).apply {
            text = "ESP Overlay"
            setTextColor(Color.WHITE)
            textSize = 15f
        }

        val aimSwitch = Switch(this).apply {
            text = "Aim Assist"
            setTextColor(Color.WHITE)
            textSize = 15f
        }

        val fovLabel = TextView(this).apply {
            text = "FOV: 90"
            setTextColor(Color.LTGRAY)
            textSize = 14f
            setPadding(0, 12, 0, 4)
        }

        val fovSeek = SeekBar(this).apply {
            max = 80
            progress = 30
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    fovLabel.text = "FOV: ${60 + progress}"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }

        val surfaceView = SurfaceView(this).apply {
            setZOrderMediaOverlay(true)
            holder.setFormat(PixelFormat.TRANSLUCENT)
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    this@FloatingService.surfaceCreated(holder)
                    nativeStatus.text = if (nativeReady) {
                        "Vulkan/ImGui: نشط"
                    } else {
                        "Vulkan/ImGui: وضع احتياطي (تحقق من Logcat)"
                    }
                }

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
                    this@FloatingService.surfaceChanged(holder, format, w, h)
                }

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    this@FloatingService.surfaceDestroyed(holder)
                }
            })
        }

        container.addView(header)
        container.addView(nativeStatus)
        container.addView(espSwitch)
        container.addView(aimSwitch)
        container.addView(fovLabel)
        container.addView(fovSeek)
        container.addView(
            surfaceView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply { topMargin = 16 }
        )

        menuView = container
        try {
            windowManager?.addView(container, params)
            menuOpen = true
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to add menuView", t)
            menuView = null
            menuOpen = false
        }
    }

    private fun closeMenu() {
        mainHandler.removeCallbacks(renderRunnable)
        removeMenuViewSafe()
        shutdownNativeSafe()
        menuOpen = false
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (!holder.surface.isValid) return
        val density = resources.displayMetrics.density
        try {
            nativeReady = nativeInit(holder.surface, density)
            if (nativeReady) {
                mainHandler.removeCallbacks(renderRunnable)
                mainHandler.post(renderRunnable)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "nativeInit failed", t)
            nativeReady = false
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (!nativeReady || width <= 0 || height <= 0) return
        try {
            nativeResize(width, height)
            nativeRender()
        } catch (t: Throwable) {
            Log.e(TAG, "nativeResize failed", t)
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        mainHandler.removeCallbacks(renderRunnable)
        shutdownNativeSafe()
    }

    private fun shutdownNativeSafe() {
        if (!nativeReady) return
        try {
            nativeShutdown()
        } catch (t: Throwable) {
            Log.e(TAG, "nativeShutdown failed", t)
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
        isStopping = true
        mainHandler.removeCallbacks(renderRunnable)
        removeMenuViewSafe()
        removeBadgeViewSafe()
        shutdownNativeSafe()
        super.onDestroy()
    }
}
