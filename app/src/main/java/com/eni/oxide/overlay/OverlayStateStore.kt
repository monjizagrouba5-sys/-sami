package com.eni.oxide.overlay

object OverlayStateStore {
    @Volatile var menuVisible: Boolean = true
        private set

    @Volatile var menuMinimized: Boolean = false
        private set

    @Volatile var aimBotEnabled: Boolean = false
        private set

    @Volatile var aimQuickButtonEnabled: Boolean = true
        private set

    @Volatile var espEnabled: Boolean = false
        private set

    @Volatile
    var fov: Float = 90f
        private set

    private val listeners = mutableSetOf<(String) -> Unit>()

    @Synchronized
    fun addListener(listener: (String) -> Unit) {
        listeners.add(listener)
    }

    @Synchronized
    fun removeListener(listener: (String) -> Unit) {
        listeners.remove(listener)
    }

    fun setMenuVisible(visible: Boolean) {
        menuVisible = visible
        notifyChange("menu_visible")
    }

    fun setMenuMinimized(minimized: Boolean) {
        menuMinimized = minimized
        notifyChange("menu_minimized")
    }

    fun setAimBot(enabled: Boolean) {
        aimBotEnabled = enabled
        notifyChange("aimbot")
    }

    fun toggleAimBot() {
        setAimBot(!aimBotEnabled)
    }

    fun setAimQuickButton(enabled: Boolean) {
        aimQuickButtonEnabled = enabled
        notifyChange("aim_quick_button")
    }

    fun setEsp(enabled: Boolean) {
        espEnabled = enabled
        notifyChange("esp")
    }

    fun updateFov(value: Float) {
        fov = value.coerceIn(60f, 140f)
        notifyChange("fov")
    }

    private fun notifyChange(key: String) {
        val snapshot = synchronized(this) { listeners.toList() }
        snapshot.forEach { it(key) }
    }
}
package com.eni.oxide.overlay

object OverlayStateStore {
    @Volatile var menuVisible: Boolean = true
        private set

    @Volatile var menuMinimized: Boolean = false
        private set

    @Volatile var aimBotEnabled: Boolean = false
        private set

    @Volatile var aimQuickButtonEnabled: Boolean = true
        private set

    @Volatile var espEnabled: Boolean = false
        private set

    @Volatile
    var fov: Float = 90f
        private set

    private val listeners = mutableSetOf<(String) -> Unit>()

    @Synchronized
    fun addListener(listener: (String) -> Unit) {
        listeners.add(listener)
    }

    @Synchronized
    fun removeListener(listener: (String) -> Unit) {
        listeners.remove(listener)
    }

    fun setMenuVisible(visible: Boolean) {
        menuVisible = visible
        notifyChange("menu_visible")
    }

    fun setMenuMinimized(minimized: Boolean) {
        menuMinimized = minimized
        notifyChange("menu_minimized")
    }

    fun setAimBot(enabled: Boolean) {
        aimBotEnabled = enabled
        notifyChange("aimbot")
    }

    fun toggleAimBot() {
        setAimBot(!aimBotEnabled)
    }

    fun setAimQuickButton(enabled: Boolean) {
        aimQuickButtonEnabled = enabled
        notifyChange("aim_quick_button")
    }

    fun setEsp(enabled: Boolean) {
        espEnabled = enabled
        notifyChange("esp")
    }

    fun updateFov(value: Float) {
        fov = value.coerceIn(60f, 140f)
        notifyChange("fov")
    }

    private fun notifyChange(key: String) {
        val snapshot = synchronized(this) { listeners.toList() }
        snapshot.forEach { it(key) }
    }
}
