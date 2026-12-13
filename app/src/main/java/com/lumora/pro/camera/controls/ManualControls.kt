@file:androidx.annotation.OptIn(markerClass = [androidx.camera.camera2.interop.ExperimentalCamera2Interop::class])

package com.lumora.pro.camera.controls

import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.Camera
import com.lumora.pro.camera.CameraCapabilities
import com.lumora.pro.camera.ProSettings
import com.lumora.pro.camera.StabilizationMode
import com.lumora.pro.camera.WhiteBalance

/** Applies [ProSettings] on top of CameraX through Camera2 interop. */
object ManualControls {

    /** @param videoFps frame rate when recording video, null in photo mode. */
    fun apply(camera: Camera, settings: ProSettings, caps: CameraCapabilities, videoFps: Int?) {
        val options = CaptureRequestOptions.Builder()

        val iso = settings.iso
        val exposure = settings.exposureNs
        val isoRange = caps.isoRange
        val exposureRange = caps.exposureRangeNs
        if (iso != null && exposure != null && isoRange != null && exposureRange != null) {
            val frameNs = videoFps?.let { NANOS_PER_SECOND / it }
            var time = exposure.coerceIn(exposureRange.first, exposureRange.last)
            // A video frame cannot be exposed longer than its own duration.
            if (frameNs != null) time = time.coerceAtMost(frameNs)
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            options.setCaptureRequestOption(
                CaptureRequest.SENSOR_SENSITIVITY,
                iso.coerceIn(isoRange.first, isoRange.last),
            )
            options.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, time)
            options.setCaptureRequestOption(CaptureRequest.SENSOR_FRAME_DURATION, maxOf(time, frameNs ?: time))
        }

        if (settings.aeLock && !settings.manualExposure && caps.aeLockSupported) {
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true)
        }

        settings.focusDistance?.takeIf { caps.minFocusDistance > 0f }?.let {
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            options.setCaptureRequestOption(
                CaptureRequest.LENS_FOCUS_DISTANCE,
                it.coerceIn(0f, caps.minFocusDistance),
            )
        }

        if (settings.whiteBalance != WhiteBalance.AUTO && settings.whiteBalance in caps.whiteBalances) {
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, settings.whiteBalance.awbMode)
        }

        // OIS moves the lens without the gyro path knowing, so it is off for gyro stabilization.
        if (caps.activeStabilization == StabilizationMode.GYRO && caps.opticalStabilization) {
            options.setCaptureRequestOption(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF,
            )
        }

        // Replaces all earlier interop options, so anything left out returns to automatic.
        Camera2CameraControl.from(camera.cameraControl).setCaptureRequestOptions(options.build())
    }

    private const val NANOS_PER_SECOND = 1_000_000_000L
}
