package com.eni.oxide.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

class FloatingService : Service() {

    companion object {
        const val ACTION_STOP = "com.eni.oxide.overlay.ACTION_STOP"
        private const val CHANNEL_ID = "oxide_overlay_channel"
        private const val NOTIFICATION_ID = 1001
        private const val TAG = "OxideOverlay"

        private var nativeLibLoaded = false

        init {
            try {
                System.loadLibrary("oxide_overlay")
                nativeLibLoaded = true
            } catch (t: Throwable) {
                nativeLibLoaded = false
                Log.e(TAG, "Failed to load oxide_overlay", t)
            }
        }
    }

    private var windowManager: WindowManager? = null
    private var menuView: View? = null
    private var nativeSurfaceReady = false
    private var isStopping = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private val renderRunnable = object : Runnable {
        override fun run() {
            if (isStopping || menuView == null || !nativeSurfaceReady || !nativeLibLoaded) return
            try {
                nativeRender()
            } catch (t: Throwable) {
                Log.e(TAG, "nativeRender crashed, stopping native loop", t)
                nativeSurfaceReady = false
                return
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
        try {
            startForegroundSafe()
        } catch (t: Throwable) {
            Log.e(TAG, "startForegroundSafe failed", t)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopServiceNow()
            return
        }

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        mainHandler.post { openMenuSafely() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopServiceNow()
            return START_NOT_STICKY
        }
        if (!isStopping && menuView == null) {
            mainHandler.post { openMenuSafely() }
        }
        return START_STICKY
    }

    private fun stopServiceNow() {
        isStopping = true
        mainHandler.removeCallbacks(renderRunnable)
        removeMenuViewSafe()
        shutdownNativeSafe()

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
                .setContentText("قائمة التحكم قيد التشغيل")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Oxide Mod Menu")
                .setContentText("قائمة التحكم قيد التشغيل")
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

    private fun overlayLayoutType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun openMenuSafely() {
        if (menuView != null || windowManager == null || isStopping) return

        val metrics = resources.displayMetrics
        val width = (metrics.widthPixels * 0.90f).toInt().coerceAtLeast(320)
        val height = (metrics.heightPixels * 0.62f).toInt().coerceAtLeast(420)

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

        val closeBtn = Button(this).apply {
            text = "إغلاق"
            setOnClickListener { stopServiceNow() }
        }

        header.addView(label)
        header.addView(closeBtn)

        val nativeStatus = TextView(this).apply {
            text = if (nativeLibLoaded) "Vulkan/ImGui: بانتظار Surface..." else "Native غير محمّل (وضع واجهة)"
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

        container.addView(header)
        container.addView(nativeStatus)
        container.addView(espSwitch)
        container.addView(aimSwitch)
        container.addView(fovLabel)
        container.addView(fovSeek)

        if (nativeLibLoaded) {
            val surfaceView = SurfaceView(this).apply {
                holder.setFormat(PixelFormat.TRANSLUCENT)
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        if (!holder.surface.isValid || isStopping) return
                        val density = resources.displayMetrics.density
                        try {
                            nativeSurfaceReady = nativeInit(holder.surface, density)
                            nativeStatus.text = if (nativeSurfaceReady) {
                                "Vulkan/ImGui: نشط"
                            } else {
                                "Vulkan/ImGui: فشل التهيئة (واجهة فقط)"
                            }
                            if (nativeSurfaceReady) {
                                mainHandler.removeCallbacks(renderRunnable)
                                mainHandler.post(renderRunnable)
                            }
                        } catch (t: Throwable) {
                            Log.e(TAG, "nativeInit failed", t)
                            nativeSurfaceReady = false
                            nativeStatus.text = "Vulkan/ImGui: استثناء أثناء التهيئة"
                        }
                    }

                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
                        if (!nativeSurfaceReady || w <= 0 || h <= 0 || isStopping) return
                        try {
                            nativeResize(w, h)
                        } catch (t: Throwable) {
                            Log.e(TAG, "nativeResize failed", t)
                        }
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        mainHandler.removeCallbacks(renderRunnable)
                        shutdownNativeSafe()
                    }
                })
            }

            container.addView(
                surfaceView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                ).apply { topMargin = 16 }
            )
        }

        menuView = container
        try {
            windowManager?.addView(container, params)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to add menuView", t)
            menuView = null
            stopServiceNow()
        }
    }

    private fun shutdownNativeSafe() {
        if (!nativeSurfaceReady || !nativeLibLoaded) return
        try {
            nativeShutdown()
        } catch (t: Throwable) {
            Log.e(TAG, "nativeShutdown failed", t)
        } finally {
            nativeSurfaceReady = false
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

    override fun onDestroy() {
        isStopping = true
        mainHandler.removeCallbacks(renderRunnable)
        removeMenuViewSafe()
        shutdownNativeSafe()
        super.onDestroy()
    }
}
