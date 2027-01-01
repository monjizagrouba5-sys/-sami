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

    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }

        statusText = TextView(this).apply {
            textSize = 16f
            text = "جاهز لتشغيل القائمة"
        }

        val startBtn = Button(this).apply {
            text = "تشغيل"
            setOnClickListener { startOverlayOrRequestPermission() }
        }

        val stopBtn = Button(this).apply {
            text = "إيقاف"
            setOnClickListener {
                try {
                    val stopIntent = Intent(this@MainActivity, FloatingService::class.java).apply {
                        action = FloatingService.ACTION_STOP
                    }
                    startService(stopIntent)
                    stopService(Intent(this@MainActivity, FloatingService::class.java))
                    statusText.text = "تم الإيقاف"
                } catch (t: Throwable) {
                    statusText.text = "تعذّر الإيقاف: ${t.javaClass.simpleName}"
                }
            }
        }

        root.addView(statusText)
        root.addView(startBtn)
        root.addView(stopBtn)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (canDrawOverlays() && statusText.text.toString().contains("الصلاحيات")) {
            startFloatingServiceSafe()
        }
    }

    private fun canDrawOverlays(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
    }

    private fun startOverlayOrRequestPermission() {
        if (!canDrawOverlays()) {
            statusText.text = "فعّل صلاحية الظهور فوق التطبيقات ثم ارجع."
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } catch (t: Throwable) {
                statusText.text = "تعذّر فتح الإعدادات: ${t.javaClass.simpleName}"
            }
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
            statusText.text = "تم إرسال أمر التشغيل"
        } catch (t: Throwable) {
            statusText.text = "فشل التشغيل: ${t.javaClass.simpleName}: ${t.message}"
        }
    }
}
