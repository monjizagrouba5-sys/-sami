package com.eni.oxide.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager

class FloatingService : Service() {

    private lateinit var windowManager: WindowManager
    private var overlayView: SurfaceView? = null
    private val handler = Handler(Looper.getMainLooper())
    private var running = false

    companion object {
        init {
            System.loadLibrary("oxide_overlay")
        }
    }

    private external fun nativeInit(surface: Surface)
    private external fun nativeResize(width: Int, height: Int)
    private external fun nativeTouch(action: Int, x: Float, y: Float)
    private external fun nativeRenderFrame()
    private external fun nativeDestroy()

    private val renderLoop = object : Runnable {
        override fun run() {
            if (!running) return
            nativeRenderFrame()
            handler.postDelayed(this, 16L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        val surfaceView = object : SurfaceView(this) {
            override fun onTouchEvent(event: MotionEvent): Boolean {
                nativeTouch(event.actionMasked, event.x, event.y)
                return true
            }
        }.apply {
            setZOrderOnTop(true)
            holder.setFormat(PixelFormat.TRANSLUCENT)
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    nativeInit(holder.surface)
                    running = true
                    handler.post(renderLoop)
                }

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                    nativeResize(width, height)
                }

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    running = false
                    handler.removeCallbacks(renderLoop)
                    nativeDestroy()
                }
            })
        }

        overlayView = surfaceView
        windowManager.addView(surfaceView, params)
    }

    private fun startForegroundNotification() {
        val channelId = "oxide_overlay_channel"
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Oxide Overlay",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }

        val notification = Notification.Builder(this, channelId)
            .setContentTitle("Oxide Mod Menu")
            .setContentText("Overlay running")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacks(renderLoop)
        overlayView?.let { windowManager.removeView(it) }
        nativeDestroy()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
