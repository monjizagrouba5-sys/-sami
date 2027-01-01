package com.eni.oxide.overlay

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    companion object {
        init {
            System.loadLibrary("oxide_overlay")
        }
    }

    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }

        statusText = TextView(this).apply {
            textSize = 16f
            text = "جاهز لتشغيل النافذة العائمة"
        }

        val startBtn = Button(this).apply {
            text = "تشغيل النافذة العائمة"
            setOnClickListener { startOverlayOrRequestPermission() }
        }

        val stopBtn = Button(this).apply {
            text = "إيقاف النافذة العائمة"
            setOnClickListener {
                val stopIntent = Intent(this@MainActivity, FloatingService::class.java).apply {
                    action = FloatingService.ACTION_STOP
                }
                startService(stopIntent)
                stopService(Intent(this@MainActivity, FloatingService::class.java))
                statusText.text = "تم إيقاف النافذة العائمة"
            }
        }

        root.addView(statusText)
        root.addView(startBtn)
        root.addView(stopBtn)
        setContentView(root)

        startOverlayOrRequestPermission()
    }

    override fun onResume() {
        super.onResume()
        if (canDrawOverlays()) {
            startFloatingServiceSafe()
        }
    }

    private fun canDrawOverlays(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
    }

    private fun startOverlayOrRequestPermission() {
        if (!canDrawOverlays()) {
            statusText.text = "فعّل إذن الظهور فوق التطبيقات ثم ارجع."
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
            return
        }
        startFloatingServiceSafe()
    }

    private fun startFloatingServiceSafe() {
        try {
            val intent = Intent(this, FloatingService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
            statusText.text = "النافذة العائمة تعمل (اضغط OXIDE لفتح القائمة)"
        } catch (t: Throwable) {
            statusText.text = "تعذّر تشغيل الخدمة: ${t.message}"
        }
    }
}
