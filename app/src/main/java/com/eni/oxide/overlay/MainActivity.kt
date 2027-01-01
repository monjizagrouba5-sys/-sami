package com.eni.oxide.overlay

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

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
                stopService(Intent(this@MainActivity, FloatingWindowService::class.java))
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
            startService(Intent(this, FloatingWindowService::class.java))
            statusText.text = "النافذة العائمة تعمل (اسحبها أو اضغط × للإغلاق)"
        } catch (t: Throwable) {
            statusText.text = "تعذّر تشغيل الخدمة: ${t.message}"
        }
    }
}
