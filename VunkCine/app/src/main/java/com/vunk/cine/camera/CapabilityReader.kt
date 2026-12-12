package com.vunk.cine.camera

import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.util.Size

object CapabilityReader {
    private val TARGET_SIZES = listOf(Size(3840, 2160), Size(1920, 1080), Size(1280, 720))
    private val TARGET_FPS = listOf(24, 25, 30, 60)

    fun readRearCamera(manager: CameraManager): CameraCapabilities {
        val id = manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it)[CameraCharacteristics.LENS_FACING] ==
                CameraMetadata.LENS_FACING_BACK
        } ?: error("Kamera belakang tidak ditemukan")
        val c = manager.getCameraCharacteristics(id)

        val map = c[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]
            ?: error("Kamera tidak melaporkan ukuran output")
        val available = map.getOutputSizes(SurfaceTexture::class.java).orEmpty().toSet()
        val resolutions = TARGET_SIZES.filter { it in available }
        check(resolutions.isNotEmpty()) { "Kamera tidak mendukung output 16:9 yang dibutuhkan" }

        val fpsRanges = c[CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES].orEmpty().toList()
        val maxFps = fpsRanges.maxOfOrNull { it.upper } ?: 30
        val capabilities = c[CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES] ?: intArrayOf()
        val awb = c[CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES] ?: intArrayOf()
        val tonemap = c[CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES] ?: intArrayOf()
        val videoStab = c[CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES] ?: intArrayOf()
        val ois = c[CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION] ?: intArrayOf()

        val focalMm = c[CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS]?.firstOrNull()
        val sensor = c[CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE]
        val focalRatio = if (focalMm != null && sensor != null && sensor.width > 0f) {
            focalMm.toDouble() / maxOf(sensor.width, sensor.height)
        } else {
            DEFAULT_FOCAL_RATIO
        }

        return CameraCapabilities(
            cameraId = id,
            resolutions = resolutions,
            fpsOptions = TARGET_FPS.filter { it <= maxFps },
            fpsRanges = fpsRanges,
            manualSensor = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in capabilities,
            isoRange = c[CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE],
            exposureRangeNs = c[CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE],
            minFocusDistance = c[CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE] ?: 0f,
            whiteBalances = WhiteBalance.entries.filter { it.awbMode in awb },
            supportsFlatProfile = CameraMetadata.TONEMAP_MODE_CONTRAST_CURVE in tonemap,
            maxTonemapPoints = c[CameraCharacteristics.TONEMAP_MAX_CURVE_POINTS] ?: 0,
            systemStabilization = CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON in videoStab,
            opticalStabilization = CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON in ois,
            focalRatio = focalRatio,
            sensorOrientation = c[CameraCharacteristics.SENSOR_ORIENTATION] ?: 90,
            realtimeTimestamps = c[CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE] ==
                CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME,
        )
    }

    /** Roughly a 27 mm equivalent phone lens. */
    private const val DEFAULT_FOCAL_RATIO = 0.75
}
