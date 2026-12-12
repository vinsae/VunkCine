package com.vunk.cine.camera

import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.TonemapCurve
import android.util.Range
import android.view.Surface
import kotlin.math.abs
import kotlin.math.ln

/** Translates [CameraSettings] into a Camera2 request, limited to what the device supports. */
object RequestFactory {

    fun build(
        device: CameraDevice,
        target: Surface,
        settings: CameraSettings,
        caps: CameraCapabilities,
    ): CaptureRequest {
        val request = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
        request.addTarget(target)
        applyExposure(request, settings, caps)
        applyFocus(request, settings, caps)

        if (settings.whiteBalance in caps.whiteBalances) {
            request.set(CaptureRequest.CONTROL_AWB_MODE, settings.whiteBalance.awbMode)
        }

        if (settings.flatProfile && caps.supportsFlatProfile) {
            request.set(CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_CONTRAST_CURVE)
            val curve = flatCurve(caps.maxTonemapPoints.coerceIn(2, 64))
            request.set(CaptureRequest.TONEMAP_CURVE, TonemapCurve(curve, curve, curve))
        }

        val system = settings.stabilization == StabilizationMode.SYSTEM && caps.systemStabilization
        if (caps.systemStabilization) {
            request.set(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                if (system) CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
                else CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
            )
        }
        if (caps.opticalStabilization) {
            // OIS moves the lens without the gyro path knowing, so it must be off for gyro EIS.
            request.set(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                if (settings.stabilization == StabilizationMode.GYRO) {
                    CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF
                } else {
                    CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
                },
            )
        }
        return request.build()
    }

    private fun applyExposure(request: CaptureRequest.Builder, s: CameraSettings, caps: CameraCapabilities) {
        val iso = caps.isoRange
        val exposure = caps.exposureRangeNs
        if (!s.autoExposure && caps.manualSensor && iso != null && exposure != null) {
            val frameNs = NANOS_PER_SECOND / s.fps
            val exposureNs = exposure.clamp((NANOS_PER_SECOND / s.shutter).coerceAtMost(frameNs))
            request.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            request.set(CaptureRequest.SENSOR_SENSITIVITY, iso.clamp(s.iso))
            request.set(CaptureRequest.SENSOR_EXPOSURE_TIME, exposureNs)
            request.set(CaptureRequest.SENSOR_FRAME_DURATION, frameNs)
        } else {
            request.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
            bestFpsRange(caps.fpsRanges, s.fps)?.let {
                request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it)
            }
        }
    }

    private fun applyFocus(request: CaptureRequest.Builder, s: CameraSettings, caps: CameraCapabilities) {
        if (caps.minFocusDistance <= 0f) return // fixed focus lens
        if (s.autoFocus) {
            request.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        } else {
            request.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            request.set(
                CaptureRequest.LENS_FOCUS_DISTANCE,
                s.focusDistance.coerceIn(0f, caps.minFocusDistance),
            )
        }
    }

    /** Prefers a fixed range at the requested rate, otherwise the closest one. */
    private fun bestFpsRange(ranges: List<Range<Int>>, fps: Int): Range<Int>? =
        ranges.minByOrNull { abs(it.upper - fps) * 100 + abs(it.upper - it.lower) }

    /** Log-like curve as (input, output) pairs: lifts shadows to keep more grading room. */
    private fun flatCurve(points: Int): FloatArray {
        val curve = FloatArray(points * 2)
        for (i in 0 until points) {
            val x = i.toFloat() / (points - 1)
            curve[i * 2] = x
            curve[i * 2 + 1] = ln(1 + LOG_GAIN * x) / ln(1 + LOG_GAIN)
        }
        return curve
    }

    private const val NANOS_PER_SECOND = 1_000_000_000L
    private const val LOG_GAIN = 40f
}
