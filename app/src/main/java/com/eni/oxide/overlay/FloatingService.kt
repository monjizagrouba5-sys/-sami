package com.eni.oxide.overlay

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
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
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            setBackgroundColor(Color.parseColor("#0D1117"))
        }

        val title = TextView(this).apply {
            text = "Oxide Overlay Controller"
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        statusText = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#90CAF9"))
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 36)
        }

        val permissionBtn = Button(this).apply {
            text = "منح صلاحية العرض فوق التطبيقات"
            setOnClickListener { openOverlayPermissionSettings() }
        }

        val startBtn = Button(this).apply {
            text = "تشغيل القائمة العائمة"
            setOnClickListener { startOverlayServiceSafe() }
        }

        val stopBtn = Button(this).apply {
            text = "إيقاف الخدمة"
            setOnClickListener {
                stopService(Intent(this@MainActivity, FloatingService::class.java))
                refreshStatus()
            }
        }

        root.addView(title)
        root.addView(statusText)
        root.addView(permissionBtn)
        root.addView(startBtn)
        root.addView(stopBtn)

        setContentView(root)
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun refreshStatus() {
        statusText.text = if (hasOverlayPermission()) {
            "الصلاحية مفعّلة — يمكنك تشغيل الخدمة يدويًا"
        } else {
            "الصلاحية غير مفعّلة — اضغط منح الصلاحية أولًا"
        }
    }

    private fun hasOverlayPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
    }

    private fun openOverlayPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }
    }

    private fun startOverlayServiceSafe() {
        if (!hasOverlayPermission()) {
            openOverlayPermissionSettings()
            return
        }

        OverlayStateStore.menuVisible = true
        OverlayStateStore.aimQuickButtonEnabled = true

        val intent = Intent(this, FloatingService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        refreshStatus()
    }
}
