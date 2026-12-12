package com.lumora.pro.settings

import android.content.Context
import com.lumora.pro.camera.BindRequest
import com.lumora.pro.camera.CaptureMode
import com.lumora.pro.camera.Lens
import com.lumora.pro.camera.VideoResolution

data class Preferences(
    val grid: Boolean = true,
    val level: Boolean = true,
    val shutterSound: Boolean = true,
    val haptics: Boolean = true,
)

/** Persists user choices between launches. */
class SettingsRepository(context: Context) {
    private val store = context.getSharedPreferences("lumora", Context.MODE_PRIVATE)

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
        stabilization = store.getBoolean("stabilization", true),
    )

    fun saveCamera(value: BindRequest) {
        store.edit()
            .putString("lens", value.lens.name)
            .putString("mode", value.mode.name)
            .putString("resolution", value.resolution.name)
            .putInt("fps", value.fps)
            .putInt("bitrate", value.bitrateMbps)
            .putBoolean("stabilization", value.stabilization)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOr(key: String, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == store.getString(key, null) } ?: fallback
}
