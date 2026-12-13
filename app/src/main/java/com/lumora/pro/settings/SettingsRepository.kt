package com.lumora.pro.settings

import android.content.Context
import com.lumora.pro.camera.BindRequest
import com.lumora.pro.camera.CaptureMode
import com.lumora.pro.camera.Enhance
import com.lumora.pro.camera.Lens
import com.lumora.pro.camera.ProSettings
import com.lumora.pro.camera.StabilizationMode
import com.lumora.pro.camera.VideoResolution
import com.lumora.pro.stabilization.StabilizerStrength

data class Preferences(
    val grid: Boolean = true,
    val level: Boolean = true,
    val shutterSound: Boolean = true,
    val haptics: Boolean = true,
)

/** Persists user choices between launches. */
class SettingsRepository(context: Context) {
    private val store = context.getSharedPreferences("lumora", Context.MODE_PRIVATE)

    /** True only the first time it is called after installing. */
    fun consumeFirstLaunch(): Boolean {
        val first = !store.getBoolean("launched", false)
        if (first) store.edit().putBoolean("launched", true).apply()
        return first
    }

    fun loadPreferences() = Preferences(
        grid = store.getBoolean("grid", true),
        level = store.getBoolean("level", true),
        shutterSound = store.getBoolean("sound", true),
        haptics = store.getBoolean("haptics", true),
    )

    fun savePreferences(value: Preferences) {
        store.edit()
            .putBoolean("grid", value.grid)
            .putBoolean("level", value.level)
            .putBoolean("sound", value.shutterSound)
            .putBoolean("haptics", value.haptics)
            .apply()
    }

    fun loadCamera() = BindRequest(
        lens = enumOr("lens", Lens.BACK),
        mode = enumOr("mode", CaptureMode.PHOTO),
        resolution = enumOr("resolution", VideoResolution.FHD),
        fps = store.getInt("fps", 30),
        bitrateMbps = store.getInt("bitrate", 0),
        stabilization = enumOr("stabMode", StabilizationMode.AUTO),
        raw = store.getBoolean("raw", false),
        enhance = enumOr("enhanceMode", Enhance.OFF),
    )

    /** A locked ISO and shutter survive restarts. */
    fun loadPro(): ProSettings {
        val iso = store.getInt("lockedIso", 0)
        val exposure = store.getLong("lockedExposure", 0)
        return if (iso > 0 && exposure > 0) ProSettings(iso = iso, exposureNs = exposure) else ProSettings()
    }

    fun savePro(value: ProSettings) {
        store.edit()
            .putInt("lockedIso", value.iso ?: 0)
            .putLong("lockedExposure", value.exposureNs ?: 0L)
            .apply()
    }

    fun loadStrength() = enumOr("strength", StabilizerStrength.LOW)

    fun saveStrength(value: StabilizerStrength) {
        store.edit().putString("strength", value.name).apply()
    }

    fun saveCamera(value: BindRequest) {
        store.edit()
            .putString("lens", value.lens.name)
            .putString("mode", value.mode.name)
            .putString("resolution", value.resolution.name)
            .putInt("fps", value.fps)
            .putInt("bitrate", value.bitrateMbps)
            .putString("stabMode", value.stabilization.name)
            .putBoolean("raw", value.raw)
            .putString("enhanceMode", value.enhance.name)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOr(key: String, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == store.getString(key, null) } ?: fallback
}
