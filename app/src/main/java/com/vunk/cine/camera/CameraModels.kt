package com.vunk.cine.camera

import android.hardware.camera2.CameraMetadata
import android.util.Range
import android.util.Size
import com.vunk.cine.core.StabilizerStrength

enum class StabilizationMode(val label: String) { OFF("Mati"), GYRO("Gyro EIS"), SYSTEM("Sistem HP") }

enum class WhiteBalance(val label: String, val awbMode: Int) {
    AUTO("Auto", CameraMetadata.CONTROL_AWB_MODE_AUTO),
    DAYLIGHT("Siang", CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT),
    CLOUDY("Mendung", CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT),
    TUNGSTEN("Tungsten", CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT),
    FLUORESCENT("Neon", CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT),
}

data class CameraSettings(
    val resolution: Size = Size(1920, 1080),
    val fps: Int = 30,
    val autoExposure: Boolean = true,
    val iso: Int = 200,
    /** Shutter speed is 1 / shutter seconds. */
    val shutter: Int = 60,
    val autoFocus: Boolean = true,
    /** Diopters: 0 is infinity. */
    val focusDistance: Float = 0f,
    val whiteBalance: WhiteBalance = WhiteBalance.AUTO,
    val flatProfile: Boolean = false,
    val stabilization: StabilizationMode = StabilizationMode.OFF,
    val strength: StabilizerStrength = StabilizerStrength.MEDIUM,
    val peaking: Boolean = false,
    val zebra: Boolean = false,
)

data class CameraCapabilities(
    val cameraId: String,
    val resolutions: List<Size>,
    val fpsOptions: List<Int>,
    val fpsRanges: List<Range<Int>>,
    val manualSensor: Boolean,
    val isoRange: Range<Int>?,
    val exposureRangeNs: Range<Long>?,
    val minFocusDistance: Float,
    val whiteBalances: List<WhiteBalance>,
    val supportsFlatProfile: Boolean,
    val maxTonemapPoints: Int,
    val systemStabilization: Boolean,
    val opticalStabilization: Boolean,
    val focalRatio: Double,
    val sensorOrientation: Int,
    val realtimeTimestamps: Boolean,
)
