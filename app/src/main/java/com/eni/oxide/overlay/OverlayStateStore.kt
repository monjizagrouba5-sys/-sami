package com.eni.oxide.overlay

object OverlayStateStore {
    @Volatile var menuVisible: Boolean = true
    @Volatile var aimBotEnabled: Boolean = false
    @Volatile var aimQuickButtonEnabled: Boolean = true
    @Volatile var espEnabled: Boolean = false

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

    fun setAimBot(enabled: Boolean) {
        aimBotEnabled = enabled
        notifyChange("aimbot")
    }

    fun toggleAimBot() {
        setAimBot(!aimBotEnabled)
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
