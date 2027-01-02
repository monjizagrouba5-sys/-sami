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
        private var nativeDisabledByCrash = false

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

    private var isMenuMinimized = false
    private var menuWidthPx = 0

    private var nativeReady = false
    private var destroyed = false

    private val stateListener: (String) -> Unit = { key ->
        mainHandler.post {
            if (destroyed) return@post
            if (key == "aimbot") {
                updateAimButtonStyle()
            }
            syncStateToNative()
        }
    }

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
        val minWidth = dp(240)
        val maxWidth = (metrics.widthPixels * 0.94f).toInt().coerceAtLeast(minWidth)
        if (menuWidthPx <= 0) {
            menuWidthPx = (metrics.widthPixels * 0.85f).toInt().coerceIn(minWidth, maxWidth)
        }

        val params = WindowManager.LayoutParams(
            if (isMenuMinimized) WindowManager.LayoutParams.WRAP_CONTENT else menuWidthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(18)
            y = dp(90)
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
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
            text = if (isMenuMinimized) "Oxide" else "Oxide Mod Menu"
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(0, 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val toggleSizeBtn = Button(context).apply {
            text = if (isMenuMinimized) "+" else "-"
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener {
                isMenuMinimized = !isMenuMinimized
                rebuildMenuWindow()
            }
        }

        val hideBtn = Button(context).apply {
            text = "إخفاء"
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener {
                OverlayStateStore.menuVisible = false
                removeMenuWindow()
            }
        }

        val stopBtn = Button(context).apply {
            text = "إيقاف"
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { onRequestStopService() }
        }

        header.addView(title)
        header.addView(toggleSizeBtn)
        if (!isMenuMinimized) {
            header.addView(hideBtn)
            header.addView(stopBtn)
        }

        var dragStartX = 0
        var dragStartY = 0
        var touchDownX = 0f
        var touchDownY = 0f

        header.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    dragStartX = params.x
                    dragStartY = params.y
                    touchDownX = event.rawX
                    touchDownY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = (dragStartX + (event.rawX - touchDownX).toInt())
                        .coerceIn(0, (metrics.widthPixels - dp(120)).coerceAtLeast(0))
                    params.y = (dragStartY + (event.rawY - touchDownY).toInt())
                        .coerceIn(0, (metrics.heightPixels - dp(80)).coerceAtLeast(0))
                    safeUpdateView(container, params)
                    true
                }
                else -> false
            }
        }

        container.addView(header)

        if (!isMenuMinimized) {
            val nativeStatus = TextView(context).apply {
                text = when {
                    nativeDisabledByCrash -> "Native: معطّل مؤقتًا بعد خطأ"
                    nativeLoaded -> "Native: محمّل (Vulkan Safe Mode)"
                    else -> "Native: غير محمّل"
                }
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

            val resizeBar = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, 0)
            }

            val resizeHandle = TextView(context).apply {
                text = "⤡ سحب لتغيير العرض"
                textSize = 12f
                setTextColor(Color.parseColor("#B0BEC5"))
                setPadding(dp(10), dp(6), dp(6), dp(4))
            }

            var resizeStartWidth = menuWidthPx
            var resizeDownX = 0f

            resizeHandle.setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        resizeStartWidth = params.width
                        resizeDownX = event.rawX
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val deltaX = (event.rawX - resizeDownX).toInt()
                        val newWidth = (resizeStartWidth + deltaX).coerceIn(minWidth, maxWidth)
                        menuWidthPx = newWidth
                        params.width = newWidth
                        safeUpdateView(container, params)
                        true
                    }
                    else -> false
                }
            }

            resizeBar.addView(resizeHandle)

            container.addView(nativeStatus)
            container.addView(aimSwitch)
            container.addView(quickBtnSwitch)
            container.addView(espSwitch)
            container.addView(fovLabel)
            container.addView(fovSeek)
            container.addView(resizeBar)
        }

        menuView = container
        menuParams = params
        safeAddView(container, params)
        nativeReady = nativeLoaded && !nativeDisabledByCrash
        syncStateToNative()
    }

    private fun rebuildMenuWindow() {
        val prevX = menuParams?.x ?: dp(18)
        val prevY = menuParams?.y ?: dp(90)
        removeMenuWindow()
        showMenuWindow()
        val currentView = menuView
        val currentParams = menuParams
        if (currentView != null && currentParams != null) {
            currentParams.x = prevX
            currentParams.y = prevY
            safeUpdateView(currentView, currentParams)
        }
    }

    private fun syncStateToNative() {
        if (!nativeReady || !nativeLoaded || nativeDisabledByCrash) return
        try {
            nativeSetConfig(
                OverlayStateStore.aimBotEnabled,
                OverlayStateStore.espEnabled,
                OverlayStateStore.fov
            )
        } catch (t: Throwable) {
            Log.e(TAG, "nativeSetConfig failed; disabling native calls", t)
            nativeDisabledByCrash = true
            nativeReady = false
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
        menuView?.let { safeRemoveView(it) }
        menuView = null
        menuParams = null
        nativeReady = false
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

    fun destroyAll() {
        destroyed = true
        OverlayStateStore.removeListener(stateListener)
        mainHandler.removeCallbacksAndMessages(null)
        removeMenuWindow()
        removeAimQuickButton()
    }
}
