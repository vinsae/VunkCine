@file:androidx.annotation.OptIn(markerClass = [androidx.camera.camera2.interop.ExperimentalCamera2Interop::class])

package com.lumora.pro.camera

import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.os.SystemClock
import android.util.Range
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.DynamicRange
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.MeteringPoint
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.TimeUnit

/** Result of binding the camera use cases. Exactly one of [imageCapture] and [videoCapture] is set. */
class BoundCamera(
    val camera: Camera,
    val capabilities: CameraCapabilities,
    val imageCapture: ImageCapture?,
    val videoCapture: VideoCapture<Recorder>?,
    val hasFrontCamera: Boolean,
    val request: BindRequest,
)

/** Owns the CameraX use cases. Call from the main thread. */
class CameraSession(
    private val context: Context,
    private val onExposure: (LiveExposure) -> Unit,
) {
    private var provider: ProcessCameraProvider? = null
    private var lastReportMs = 0L

    suspend fun bind(
        owner: LifecycleOwner,
        surfaceProvider: Preview.SurfaceProvider,
        requested: BindRequest,
        rotation: Int,
    ): BoundCamera {
        val cameras = ProcessCameraProvider.awaitInstance(context)
        provider = cameras
        cameras.unbindAll()

        val hasBack = cameras.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
        val hasFront = cameras.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
        check(hasBack || hasFront) { "Tidak ada kamera di perangkat ini" }
        val lens = when {
            requested.lens == Lens.FRONT && hasFront -> Lens.FRONT
            hasBack -> Lens.BACK
            else -> Lens.FRONT
        }
        val selector =
            if (lens == Lens.FRONT) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA

        val info = cameras.getCameraInfo(selector)
        val videoInfo = Recorder.getVideoCapabilities(info)
        val qualities = videoInfo.getSupportedQualities(DynamicRange.SDR)
        val resolutions = VideoResolution.entries.filter { it.quality in qualities }
        val fpsRanges = info.supportedFrameRateRanges
        val frameRates = listOf(24, 25, 30, 60).filter { Range(it, it) in fpsRanges }

        val request = requested.copy(
            lens = lens,
            resolution = requested.resolution.takeIf { it in resolutions }
                ?: resolutions.lastOrNull { it != VideoResolution.UHD }
                ?: requested.resolution,
        )
        val isVideo = request.mode == CaptureMode.VIDEO

        val preview = buildPreview(isVideo)
        preview.setSurfaceProvider(surfaceProvider)

        var imageCapture: ImageCapture? = null
        var videoCapture: VideoCapture<Recorder>? = null
        val capture = if (isVideo) {
            // The saved preference is kept even when this camera cannot stabilize.
            val stabilize = request.stabilization && videoInfo.isStabilizationSupported
            buildVideoCapture(request, frameRates, stabilize).also {
                it.targetRotation = rotation
                videoCapture = it
            }
        } else {
            ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setResolutionSelector(aspect(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY))
                .build()
                .also {
                    it.targetRotation = rotation
                    imageCapture = it
                }
        }

        val camera = cameras.bindToLifecycle(owner, selector, preview, capture)
        return BoundCamera(
            camera = camera,
            capabilities = readCapabilities(camera, resolutions, frameRates, videoInfo.isStabilizationSupported),
            imageCapture = imageCapture,
            videoCapture = videoCapture,
            hasFrontCamera = hasFront && hasBack,
            request = request,
        )
    }

    fun unbind() {
        provider?.unbindAll()
    }

    fun focus(camera: Camera, point: MeteringPoint) {
        val action = FocusMeteringAction.Builder(point).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
        camera.cameraControl.startFocusAndMetering(action)
    }

    private fun buildPreview(isVideo: Boolean): Preview {
        val builder = Preview.Builder().setResolutionSelector(
            aspect(
                if (isVideo) AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                else AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY,
            ),
        )
        Camera2Interop.Extender(builder).setSessionCaptureCallback(exposureCallback)
        return builder.build()
    }

    private fun aspect(strategy: AspectRatioStrategy) =
        ResolutionSelector.Builder().setAspectRatioStrategy(strategy).build()

    private fun buildVideoCapture(
        request: BindRequest,
        frameRates: List<Int>,
        stabilize: Boolean,
    ): VideoCapture<Recorder> {
        val recorder = Recorder.Builder()
            .setQualitySelector(
                QualitySelector.from(
                    request.resolution.quality,
                    FallbackStrategy.lowerQualityOrHigherThan(request.resolution.quality),
                ),
            )
        if (request.bitrateMbps > 0) recorder.setTargetVideoEncodingBitRate(request.bitrateMbps * 1_000_000)

        val video = VideoCapture.Builder(recorder.build())
            .setVideoStabilizationEnabled(stabilize)
        if (request.fps in frameRates) video.setTargetFrameRate(Range(request.fps, request.fps))
        return video.build()
    }

    private fun readCapabilities(
        camera: Camera,
        resolutions: List<VideoResolution>,
        frameRates: List<Int>,
        stabilization: Boolean,
    ): CameraCapabilities {
        val info = camera.cameraInfo
        val camera2 = Camera2CameraInfo.from(info)
        fun <T> read(key: CameraCharacteristics.Key<T>): T? = camera2.getCameraCharacteristic(key)

        val manual = read(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            ?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) == true
        val iso = read(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val exposure = read(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val awb = read(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES) ?: intArrayOf()
        val exposureState = info.exposureState
        val zoom = info.zoomState.value

        return CameraCapabilities(
            hasFlash = info.hasFlashUnit(),
            minZoom = zoom?.minZoomRatio ?: 1f,
            maxZoom = zoom?.maxZoomRatio ?: 1f,
            isoRange = if (manual && iso != null) iso.lower..iso.upper else null,
            exposureRangeNs = if (manual && exposure != null) exposure.lower..exposure.upper else null,
            minFocusDistance = if (manual) read(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f else 0f,
            whiteBalances = WhiteBalance.entries.filter { it.awbMode in awb },
            resolutions = resolutions,
            frameRates = frameRates,
            videoStabilization = stabilization,
            evRange = if (exposureState.isExposureCompensationSupported) {
                exposureState.exposureCompensationRange.lower..exposureState.exposureCompensationRange.upper
            } else {
                0..0
            },
            evStep = exposureState.exposureCompensationStep.toFloat(),
        )
    }

    private val exposureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult,
        ) {
            // A few updates per second are enough for the readout.
            val now = SystemClock.elapsedRealtime()
            if (now - lastReportMs < REPORT_INTERVAL_MS) return
            lastReportMs = now
            onExposure(
                LiveExposure(
                    result[CaptureResult.SENSOR_SENSITIVITY],
                    result[CaptureResult.SENSOR_EXPOSURE_TIME],
                ),
            )
        }
    }

    private companion object {
        const val REPORT_INTERVAL_MS = 250L
    }
}
