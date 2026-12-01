package com.lypix66.smartremoteai.data

import android.content.Context
import com.lypix66.smartremoteai.protocol.KeyCode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class DoubleTapAction(val label: String, val keyCode: Int?) {
    BACK("Retour", KeyCode.BACK),
    HOME("Accueil", KeyCode.HOME),
    PLAY_PAUSE("Lecture / Pause", KeyCode.MEDIA_PLAY_PAUSE),
    NONE("Aucune action", null),
}

data class Settings(
    val haptics: Boolean = true,
    val autoReconnect: Boolean = true,
    val doubleTap: DoubleTapAction = DoubleTapAction.BACK,
    val touchSensitivity: Float = 1f,
    val onboardingDone: Boolean = false,
)

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    fun update(transform: (Settings) -> Settings) {
        val next = transform(_settings.value)
        prefs.edit()
            .putBoolean("haptics", next.haptics)
            .putBoolean("autoReconnect", next.autoReconnect)
            .putString("doubleTap", next.doubleTap.name)
            .putFloat("touchSensitivity", next.touchSensitivity)
            .putBoolean("onboardingDone", next.onboardingDone)
            .apply()
        _settings.value = next
    }

    private fun read() = Settings(
        haptics = prefs.getBoolean("haptics", true),
        autoReconnect = prefs.getBoolean("autoReconnect", true),
        doubleTap = runCatching { DoubleTapAction.valueOf(prefs.getString("doubleTap", null)!!) }.getOrDefault(DoubleTapAction.BACK),
        touchSensitivity = prefs.getFloat("touchSensitivity", 1f),
        onboardingDone = prefs.getBoolean("onboardingDone", false),
    )
}
