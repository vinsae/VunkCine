package com.lumora.pro.camera

import android.hardware.camera2.CameraMetadata
import android.util.Size
import androidx.camera.core.ImageCapture
import androidx.camera.extensions.ExtensionMode
import androidx.camera.video.Quality

enum class CaptureMode(val label: String) {
    PHOTO("FOTO"),
    VIDEO("VIDEO"),
    LIVE("LIVE PHOTO"),
}

enum class Lens { BACK, FRONT }

enum class VideoResolution(val label: String, val quality: Quality, val width: Int, val height: Int) {
    HD("720p", Quality.HD, 1280, 720),
    FHD("1080p", Quality.FHD, 1920, 1080),
    UHD("4K", Quality.UHD, 3840, 2160),
    ;

    val size: Size get() = Size(width, height)
}

enum class FlashMode(val imageCaptureMode: Int) {
    OFF(ImageCapture.FLASH_MODE_OFF),
    AUTO(ImageCapture.FLASH_MODE_AUTO),
    ON(ImageCapture.FLASH_MODE_ON),
}

enum class WhiteBalance(val label: String, val awbMode: Int) {
    AUTO("Auto", CameraMetadata.CONTROL_AWB_MODE_AUTO),
    DAYLIGHT("Siang", CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT),
    CLOUDY("Mendung", CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT),
    TUNGSTEN("Tungsten", CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT),
    FLUORESCENT("Neon", CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT),
}

/** Manual controls. Null means automatic. ISO and shutter are manual together. */
data class ProSettings(
    val iso: Int? = null,
    val exposureNs: Long? = null,
    /** Diopters: 0 is infinity. */
    val focusDistance: Float? = null,
    val whiteBalance: WhiteBalance = WhiteBalance.AUTO,
    /** Exposure lock for cameras without manual ISO. */
    val aeLock: Boolean = false,
) {
    val isoLocked: Boolean get() = manualExposure || aeLock

    val manualExposure: Boolean get() = iso != null && exposureNs != null
}

enum class StabilizationMode(val label: String) {
    AUTO("Auto"),
    HARDWARE("Hardware"),
    GYRO("Gyro Assisted"),
    IMAGE("Dari gambar"),
    OFF("Mati"),
}

/** What the lens can do by itself. */
enum class FocusKind {
    CONTINUOUS,
    /** Can focus when asked, but does not keep focusing: the app has to ask repeatedly. */
    SINGLE,
    /** The lens cannot move. */
    FIXED,
}

/** Multi-frame processing provided by the phone maker, for still photos. */
enum class Enhance(val label: String, val extensionMode: Int) {
    OFF("Mati", ExtensionMode.NONE),
    AUTO("Auto", ExtensionMode.AUTO),
    HDR("HDR", ExtensionMode.HDR),
    NIGHT("Malam", ExtensionMode.NIGHT),
}

/** Everything that requires the CameraX use cases to be rebound when it changes. */
data class BindRequest(
    val lens: Lens,
    val mode: CaptureMode,
    val resolution: VideoResolution,
    val fps: Int,
    /** 0 lets the encoder choose. */
    val bitrateMbps: Int,
    val stabilization: StabilizationMode,
    /** Save a DNG next to each JPEG, when the camera can. */
    val raw: Boolean,
    /** A color LUT is switched on. */
    val lut: Boolean = false,
    /** Record the LUT into video files instead of only showing it. */
    val bakeLut: Boolean = false,
    val enhance: Enhance = Enhance.OFF,
    /** A specific rear camera, or null for the default one. */
    val auxCameraId: String? = null,
)

/** What the bound camera can actually do, read from the device. */
data class CameraCapabilities(
    val hasFlash: Boolean = false,
    val minZoom: Float = 1f,
    val maxZoom: Float = 1f,
    val isoRange: IntRange? = null,
    val exposureRangeNs: LongRange? = null,
    val minFocusDistance: Float = 0f,
    val whiteBalances: List<WhiteBalance> = listOf(WhiteBalance.AUTO),
    val resolutions: List<VideoResolution> = emptyList(),
    val frameRates: List<Int> = emptyList(),
    val hardwareStabilization: Boolean = false,
    val gyroStabilization: Boolean = false,
    /** What is really running for the current binding: HARDWARE, GYRO, IMAGE or OFF. */
    val activeStabilization: StabilizationMode = StabilizationMode.OFF,
    val opticalStabilization: Boolean = false,
    val rawSupported: Boolean = false,
    val enhancements: List<Enhance> = emptyList(),
    val activeEnhance: Enhance = Enhance.OFF,
    val auxLenses: List<AuxLens> = emptyList(),
    val lutShown: Boolean = false,
    val focusKind: FocusKind = FocusKind.CONTINUOUS,
    val aeLockSupported: Boolean = false,
    val lutRecorded: Boolean = false,
    val evRange: IntRange = 0..0,
    val evStep: Float = 0f,
)

/** Values reported by the sensor for recent frames. */
data class LiveExposure(val iso: Int? = null, val exposureNs: Long? = null)

fun formatShutter(exposureNs: Long): String {
    val seconds = exposureNs / 1e9
    return if (seconds >= 1) "${Math.round(seconds)}s" else "1/${Math.round(1 / seconds)}"
}
