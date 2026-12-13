package com.lumora.pro.device

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.media.MediaRecorder

data class CompatibilityItem(val name: String, val available: Boolean, val detail: String)

data class CompatibilityReport(val items: List<CompatibilityItem>, val recommendation: String)

/** Reads hardware capabilities from the Android APIs. Blocking: call from a background thread. */
class DeviceScanner(private val context: Context) {

    fun scan(): CompatibilityReport {
        val cameraManager = context.getSystemService(CameraManager::class.java)
        val sensors = context.getSystemService(SensorManager::class.java)
        val cameras = cameraManager.cameraIdList.map { cameraManager.getCameraCharacteristics(it) }
        val back = cameras.firstOrNull { it.facing() == CameraMetadata.LENS_FACING_BACK }
        val front = cameras.firstOrNull { it.facing() == CameraMetadata.LENS_FACING_FRONT }

        val gyro = sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
        val accelerometer = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
        val eis = back.has(
            CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES,
            CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON,
        )
        val ois = back.has(
            CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION,
            CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON,
        )
        val manual = back.has(
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES,
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR,
        )
        val raw = back.has(
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES,
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW,
        )

        val map = back?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val photo = map?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width.toLong() * it.height }
        val video = map?.getOutputSizes(MediaRecorder::class.java)?.maxByOrNull { it.width.toLong() * it.height }
        val maxFps = back?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?.maxOfOrNull { it.upper }

        val items = listOf(
            item("Kamera belakang", back != null),
            item("Kamera depan", front != null),
            item("Giroskop", gyro),
            item("Akselerometer", accelerometer),
            item("EIS (stabilisasi elektronik)", eis),
            item("OIS (stabilisasi optik)", ois),
            item("Kontrol sensor manual", manual),
            item("RAW / DNG", raw),
            item("Foto maksimum", photo != null, photo?.let { "${it.width} × ${it.height}" }),
            item("Video maksimum", video != null, video?.let { "${it.width} × ${it.height}" }),
            item("FPS maksimum", maxFps != null, maxFps?.let { "$it fps" }),
        )

        val advice = buildList {
            add(
                when {
                    ois || eis -> "Nyalakan stabilisasi video. Mulai dari 1080p 30 fps."
                    gyro -> "Tidak ada stabilisasi bawaan. Mode video memakai Gyro Assisted otomatis (eksperimental)."
                    else -> "Tanpa EIS bawaan dan giroskop. Mode video memakai stabilisasi dari gambar (eksperimental)."
                },
            )
            if (!manual) add("ISO, shutter, dan fokus manual tidak didukung; gunakan kompensasi exposure.")
        }
        return CompatibilityReport(items, advice.joinToString(" "))
    }

    private fun CameraCharacteristics.facing() = get(CameraCharacteristics.LENS_FACING)

    private fun CameraCharacteristics?.has(key: CameraCharacteristics.Key<IntArray>, value: Int): Boolean =
        this?.get(key)?.contains(value) == true

    private fun item(name: String, available: Boolean, detail: String? = null) =
        CompatibilityItem(name, available, detail ?: if (available) "Tersedia" else "Tidak tersedia")
}
