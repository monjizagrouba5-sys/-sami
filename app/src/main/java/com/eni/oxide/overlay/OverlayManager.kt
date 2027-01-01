package com.eni.oxide.overlay

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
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
import kotlin.math.abs

class OverlayManager(
    private val context: Context,
    private val onRequestStopService: () -> Unit
) {
    companion object {
        private const val TAG = "OxideOverlay"
        private var nativeLoaded = false

        init {
            try {
                System.loadLibrary("oxide_overlay")
                nativeLoaded = true
            } catch (t: Throwable) {
                nativeLoaded = false
                Log.e(TAG, "Failed to load oxide_overlay", t)
            }
        }
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var menuView: View? = null
    private var menuParams: WindowManager.LayoutParams? = null
    private var aimButtonView: View? = null
    private var aimButtonParams: WindowManager.LayoutParams? = null

    private var nativeReady = false
    private var destroyed = false

    private val renderRunnable = object : Runnable {
        override fun run() {
            if (destroyed || menuView == null || !nativeReady || !nativeLoaded) return
            try {
                nativeRender()
            } catch (t: Throwable) {
                Log.e(TAG, "nativeRender stopped safely", t)
                nativeReady = false
                return
            }
            mainHandler.postDelayed(this, 33L)
        }
    }

    private val stateListener: (String) -> Unit = { key ->
        mainHandler.post {
            if (destroyed) return@post
            if (key == "aimbot") {
                updateAimButtonStyle()
            }
            syncStateToNative()
        }
    }

    private external fun nativeInit(surface: android.view.Surface, density: Float): Boolean
    private external fun nativeResize(width: Int, height: Int)
    private external fun nativeRender()
    private external fun nativeShutdown()
    private external fun nativeSetConfig(aimBot: Boolean, esp: Boolean, fov: Float)

    init {
        OverlayStateStore.addListener(stateListener)
    }

    private fun overlayType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    fun showAll() {
        if (destroyed) return
        if (OverlayStateStore.aimQuickButtonEnabled) {
            showAimQuickButton()
        }
        if (OverlayStateStore.menuVisible) {
            showMenuWindow()
        }
    }

    fun showAimQuickButton() {
        if (destroyed || aimButtonView != null) return

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(180)
        }

        val btn = TextView(context).apply {
            text = "AIM"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = createPillDrawable(Color.parseColor("#CC263238"))
        }

        var initialX = 0
        var initialY = 0
        var downX = 0f
        var downY = 0f
        var moved = false

        btn.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    downX = event.rawX
                    downY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    safeUpdateView(btn, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        OverlayStateStore.toggleAimBot()
                    }
                    true
                }
                else -> false
            }
        }

        aimButtonView = btn
        aimButtonParams = params
        updateAimButtonStyle()
        safeAddView(btn, params)
    }

    private fun updateAimButtonStyle() {
        val btn = aimButtonView as? TextView ?: return
        val enabled = OverlayStateStore.aimBotEnabled
        val colorInt = if (enabled) Color.parseColor("#E61B5E20") else Color.parseColor("#CC263238")
        btn.text = if (enabled) "AIM ON" else "AIM OFF"
        btn.background = createPillDrawable(colorInt)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            btn.backgroundTintList = ColorStateList.valueOf(colorInt)
        }
    }

    fun showMenuWindow() {
        if (destroyed || menuView != null) return

        val metrics = context.resources.displayMetrics
        val width = (metrics.widthPixels * 0.90f).toInt().coerceAtLeast(dp(280))
        val height = (metrics.heightPixels * 0.62f).toInt().coerceAtLeast(dp(340))

        val params = WindowManager.LayoutParams(
            width,
            height,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F210141C"))
                cornerRadius = dp(14).toFloat()
            }
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(context).apply {
            text = "Oxide Mod Menu"
            textSize = 17f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val hideBtn = Button(context).apply {
            text = "إخفاء"
            setOnClickListener {
                OverlayStateStore.menuVisible = false
                removeMenuWindow()
            }
        }

        val stopBtn = Button(context).apply {
            text = "إيقاف"
            setOnClickListener { onRequestStopService() }
        }

        header.addView(title)
        header.addView(hideBtn)
        header.addView(stopBtn)

        val nativeStatus = TextView(context).apply {
            text = if (nativeLoaded) "Native: بانتظار Surface" else "Native: غير محمّل"
            textSize = 12f
            setTextColor(Color.parseColor("#90CAF9"))
            setPadding(0, dp(8), 0, dp(8))
        }

        val aimSwitch = Switch(context).apply {
            text = "AimBot (زر مستقل)"
            isChecked = OverlayStateStore.aimBotEnabled
            setTextColor(Color.WHITE)
            setOnCheckedChangeListener { _, isChecked -> OverlayStateStore.setAimBot(isChecked) }
        }

        val quickBtnSwitch = Switch(context).apply {
            text = "إظهار زر AIM العائم"
            isChecked = OverlayStateStore.aimQuickButtonEnabled
            setTextColor(Color.WHITE)
            setOnCheckedChangeListener { _, isChecked ->
                OverlayStateStore.aimQuickButtonEnabled = isChecked
                if (isChecked) showAimQuickButton() else removeAimQuickButton()
            }
        }

        val espSwitch = Switch(context).apply {
            text = "ESP Overlay"
            isChecked = OverlayStateStore.espEnabled
            setTextColor(Color.WHITE)
            setOnCheckedChangeListener { _, isChecked -> OverlayStateStore.setEsp(isChecked) }
        }

        val fovLabel = TextView(context).apply {
            text = "FOV: ${OverlayStateStore.fov.toInt()}"
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(8), 0, dp(4))
        }

        val fovSeek = SeekBar(context).apply {
            max = 80
            progress = (OverlayStateStore.fov - 60f).toInt().coerceIn(0, 80)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = 60f + progress
                    OverlayStateStore.updateFov(value)
                    fovLabel.text = "FOV: ${value.toInt()}"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }

        container.addView(header)
        container.addView(nativeStatus)
        container.addView(aimSwitch)
        container.addView(quickBtnSwitch)
        container.addView(espSwitch)
        container.addView(fovLabel)
        container.addView(fovSeek)

        if (nativeLoaded) {
            val surfaceView = SurfaceView(context).apply {
                holder.setFormat(PixelFormat.TRANSLUCENT)
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        if (destroyed || !holder.surface.isValid) return
                        try {
                            nativeReady = nativeInit(holder.surface, context.resources.displayMetrics.density)
                            nativeStatus.text = if (nativeReady) "Vulkan/ImGui: نشط" else "Vulkan/ImGui: فشل التهيئة"
                            if (nativeReady) {
                                syncStateToNative()
                                mainHandler.removeCallbacks(renderRunnable)
                                mainHandler.post(renderRunnable)
                            }
                        } catch (t: Throwable) {
                            Log.e(TAG, "nativeInit failed", t)
                            nativeReady = false
                            nativeStatus.text = "Vulkan/ImGui: استثناء"
                        }
                    }

                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
                        if (!nativeReady || w <= 0 || h <= 0 || destroyed) return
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
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    topMargin = dp(10)
                }
            )
        }

        menuView = container
        menuParams = params
        safeAddView(container, params)
    }

    private fun syncStateToNative() {
        if (!nativeReady || !nativeLoaded) return
        try {
            nativeSetConfig(
                OverlayStateStore.aimBotEnabled,
                OverlayStateStore.espEnabled,
                OverlayStateStore.fov
            )
        } catch (_: Throwable) {
        }
    }

    private fun createPillDrawable(argbColor: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(argbColor)
            cornerRadius = dp(20).toFloat()
        }
    }

    private fun safeAddView(view: View, params: WindowManager.LayoutParams) {
        try {
            windowManager.addView(view, params)
        } catch (t: Throwable) {
            Log.e(TAG, "addView failed", t)
        }
    }

    private fun safeUpdateView(view: View, params: WindowManager.LayoutParams) {
        try {
            if (view.isAttachedToWindow) {
                windowManager.updateViewLayout(view, params)
            }
        } catch (_: Throwable) {
        }
    }

    private fun removeMenuWindow() {
        mainHandler.removeCallbacks(renderRunnable)
        menuView?.let { safeRemoveView(it) }
        menuView = null
        menuParams = null
        shutdownNativeSafe()
    }

    private fun removeAimQuickButton() {
        aimButtonView?.let { safeRemoveView(it) }
        aimButtonView = null
        aimButtonParams = null
    }

    private fun safeRemoveView(view: View) {
        try {
            if (view.isAttachedToWindow) {
                windowManager.removeViewImmediate(view)
            } else {
                windowManager.removeView(view)
            }
        } catch (_: Throwable) {
        }
    }

    private fun shutdownNativeSafe() {
        if (!nativeReady || !nativeLoaded) return
        try {
            nativeShutdown()
        } catch (t: Throwable) {
            Log.e(TAG, "nativeShutdown failed", t)
        } finally {
            nativeReady = false
        }
    }

    fun destroyAll() {
        destroyed = true
        OverlayStateStore.removeListener(stateListener)
        mainHandler.removeCallbacksAndMessages(null)
        removeMenuWindow()
        removeAimQuickButton()
    }
}
