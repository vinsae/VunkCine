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
import android.util.Size
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraEffect
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.DynamicRange
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.MeteringPoint
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.lumora.pro.effects.CameraProcessor
import com.lumora.pro.effects.GyroConfig
import com.lumora.pro.stabilization.LensModel
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/** Result of binding the camera use cases. Live Photo mode sets both captures, the other modes one. */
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
    private val onError: (String) -> Unit,
    private val onZoomRange: (min: Float, max: Float) -> Unit,
) {
    private var provider: ProcessCameraProvider? = null
    private var lastReportMs = 0L
    val processor = CameraProcessor(context, onError)

    suspend fun bind(
        owner: LifecycleOwner,
        surfaceProvider: Preview.SurfaceProvider,
        requested: BindRequest,
        rotation: Int,
        allowEnhance: Boolean = true,
        allowStabilizer: Boolean = true,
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
        val defaultSelector =
            if (lens == Lens.FRONT) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val auxLenses = if (lens == Lens.BACK) {
            runCatching { LensFinder.find(cameras.availableCameraInfos, cameras.getCameraInfo(defaultSelector)) }
                .getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val aux = auxLenses.firstOrNull { it.cameraId == requested.auxCameraId }
        val baseSelector = aux?.let { LensFinder.selectorFor(it.cameraId) } ?: defaultSelector

        val info = cameras.getCameraInfo(baseSelector)
        val videoInfo = Recorder.getVideoCapabilities(info)
        val qualities = videoInfo.getSupportedQualities(DynamicRange.SDR)
        val resolutions = VideoResolution.entries.filter { it.quality in qualities }
        val fpsRanges = info.supportedFrameRateRanges
        val frameRates = listOf(24, 25, 30, 60).filter { Range(it, it) in fpsRanges }

        val request = requested.copy(
            lens = lens,
            auxCameraId = aux?.cameraId,
            resolution = requested.resolution.takeIf { it in resolutions }
                ?: resolutions.lastOrNull { it != VideoResolution.UHD }
                ?: requested.resolution,
        )
        val isVideo = request.mode == CaptureMode.VIDEO

        // The saved preferences are kept even when this camera cannot honour them.
        val hardware = videoInfo.isStabilizationSupported
        val gyro = processor.hasGyroscope && lens == Lens.BACK
        val resolved = if (isVideo) resolveStabilization(request.stabilization, hardware, gyro) else StabilizationMode.OFF
        val software = resolved == StabilizationMode.GYRO || resolved == StabilizationMode.IMAGE
        val active = if (software && !allowStabilizer) StabilizationMode.OFF else resolved
        val stabilizing = software && allowStabilizer
        val rawSupported = ImageCapture.OUTPUT_FORMAT_RAW_JPEG in
            ImageCapture.getImageCaptureCapabilities(info).supportedOutputFormats

        // Vendor processing works on plain photos only: not with video, RAW or a LUT effect.
        val vendor = if (request.mode == CaptureMode.PHOTO) extensions(cameras) else null
        val enhancements = Enhance.entries.filter { option ->
            option != Enhance.OFF && vendor != null &&
                runCatching { vendor.isExtensionAvailable(baseSelector, option.extensionMode) }
                    .getOrDefault(false)
        }
        val blocked = !allowEnhance || (request.raw && rawSupported) || request.lut
        val enhance = request.enhance.takeIf { !blocked && it in enhancements } ?: Enhance.OFF
        val enhanced = enhance != Enhance.OFF
        val selector = if (enhanced) {
            checkNotNull(vendor).getExtensionEnabledCameraSelector(baseSelector, enhance.extensionMode)
        } else {
            baseSelector
        }

        // Extension sessions do not report per-frame values.
        // When the effect also feeds the recorder, the shared stream must be as large as the video.
        val recordsThroughEffect = isVideo && (stabilizing || (request.lut && request.bakeLut))
        val preview = buildPreview(
            isVideo,
            reportExposure = !enhanced,
            size = request.resolution.size.takeIf { recordsThroughEffect },
        )
        preview.setSurfaceProvider(surfaceProvider)

        var imageCapture: ImageCapture? = null
        var videoCapture: VideoCapture<Recorder>? = null
        if (!isVideo) {
            val builder = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                        .build(),
                )
            if (!enhanced) PhotoTuning.apply(builder, info)
            if (request.mode == CaptureMode.PHOTO && request.raw && rawSupported) {
                builder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)
            }
            imageCapture = builder.build().also { it.targetRotation = rotation }
        }
        if (isVideo) {
            videoCapture = buildVideoCapture(request, frameRates, active == StabilizationMode.HARDWARE)
                .also { it.targetRotation = rotation }
        } else if (request.mode == CaptureMode.LIVE) {
            videoCapture = buildMotionCapture().also { it.targetRotation = rotation }
        }

        val group = UseCaseGroup.Builder().addUseCase(preview)
        imageCapture?.let { group.addUseCase(it) }
        videoCapture?.let { group.addUseCase(it) }
        // One effect only: covering the video stream means the LUT lands in the file too.
        val recordLut = isVideo && request.lut && request.bakeLut
        val showLut = request.lut && (recordLut || !stabilizing)
        processor.lutAllowed = showLut
        when {
            stabilizing || recordLut ->
                group.addEffect(processor.createEffect(CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE))
            showLut -> group.addEffect(processor.createEffect(CameraEffect.PREVIEW))
        }
        val camera = try {
            cameras.bindToLifecycle(owner, selector, group.build())
        } catch (e: IllegalArgumentException) {
            // Some phones advertise an extension, or accept a stream layout, that then fails.
            return when {
                enhanced -> {
                    onError("Olahan ${enhance.label} gagal di HP ini, dimatikan")
                    bind(owner, surfaceProvider, requested, rotation, allowEnhance = false)
                }
                stabilizing -> {
                    onError("Stabilisasi software tidak didukung kombinasi kamera ini")
                    bind(owner, surfaceProvider, requested, rotation, allowStabilizer = false)
                }
                else -> throw e
            }
        }
        observeErrors(owner, camera)
        observeZoom(owner, camera)
        val capabilities = readCapabilities(camera, resolutions, frameRates).copy(
            hardwareStabilization = hardware,
            gyroStabilization = gyro,
            activeStabilization = active,
            rawSupported = rawSupported,
            enhancements = enhancements,
            activeEnhance = enhance,
            auxLenses = auxLenses,
            lutShown = showLut,
            lutRecorded = recordLut,
        )
        processor.setGyro(if (active == StabilizationMode.GYRO) readGyroConfig(camera) else null)
        processor.imageStabilization = active == StabilizationMode.IMAGE
        return BoundCamera(
            camera = camera,
            capabilities = capabilities,
            imageCapture = imageCapture,
            videoCapture = videoCapture,
            hasFrontCamera = hasFront && hasBack,
            request = request,
        )
    }

    /** Reports problems that happen after binding, such as another app taking the camera. */
    private fun observeErrors(owner: LifecycleOwner, camera: Camera) {
        val cameraState = camera.cameraInfo.cameraState
        cameraState.removeObservers(owner)
        cameraState.observe(owner) { state ->
            val error = state.error ?: return@observe
            onError(
                when (error.code) {
                    CameraState.ERROR_CAMERA_IN_USE,
                    CameraState.ERROR_MAX_CAMERAS_IN_USE -> "Kamera sedang dipakai aplikasi lain"
                    CameraState.ERROR_CAMERA_DISABLED -> "Kamera dinonaktifkan oleh sistem"
                    CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> "Matikan mode Jangan Ganggu lalu buka lagi"
                    CameraState.ERROR_STREAM_CONFIG -> "Kombinasi pengaturan ini tidak didukung kamera"
                    CameraState.ERROR_CAMERA_FATAL_ERROR -> "Kamera bermasalah, coba restart HP"
                    else -> "Kamera terganggu, mencoba lagi"
                },
            )
        }
    }

    private var extensionsManager: ExtensionsManager? = null

    private suspend fun extensions(cameras: ProcessCameraProvider): ExtensionsManager? {
        extensionsManager?.let { return it }
        val future = ExtensionsManager.getInstanceAsync(context, cameras)
        return suspendCancellableCoroutine { continuation ->
            future.addListener(
                { continuation.resume(runCatching { future.get() }.getOrNull()) },
                ContextCompat.getMainExecutor(context),
            )
        }.also { extensionsManager = it }
    }

    /** The zoom range can arrive or change after binding. */
    private fun observeZoom(owner: LifecycleOwner, camera: Camera) {
        val zoomState = camera.cameraInfo.zoomState
        zoomState.removeObservers(owner)
        zoomState.observe(owner) { onZoomRange(it.minZoomRatio, it.maxZoomRatio) }
    }

    fun unbind() {
        provider?.unbindAll()
        processor.setGyro(null)
        processor.imageStabilization = false
    }

    fun release() = processor.release()

    private fun resolveStabilization(
        wanted: StabilizationMode,
        hardware: Boolean,
        gyro: Boolean,
    ): StabilizationMode = when (wanted) {
        StabilizationMode.OFF -> StabilizationMode.OFF
        StabilizationMode.HARDWARE -> if (hardware) StabilizationMode.HARDWARE else StabilizationMode.OFF
        StabilizationMode.GYRO -> if (gyro) StabilizationMode.GYRO else StabilizationMode.IMAGE
        StabilizationMode.IMAGE -> StabilizationMode.IMAGE
        // Best first: the phone's own, then the gyroscope, then picture analysis.
        StabilizationMode.AUTO -> when {
            hardware -> StabilizationMode.HARDWARE
            gyro -> StabilizationMode.GYRO
            else -> StabilizationMode.IMAGE
        }
    }

    private fun readGyroConfig(camera: Camera): GyroConfig {
        val camera2 = Camera2CameraInfo.from(camera.cameraInfo)
        val focalMm = camera2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            ?.firstOrNull()
        val sensor = camera2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val focalRatio = if (focalMm != null && sensor != null && sensor.width > 0f) {
            focalMm.toDouble() / maxOf(sensor.width, sensor.height)
        } else {
            DEFAULT_FOCAL_RATIO
        }
        return GyroConfig(
            LensModel(focalRatio, camera2.getCameraCharacteristic(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90),
            camera2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) ==
                CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME,
        )
    }

    fun focus(camera: Camera, point: MeteringPoint) {
        val action = FocusMeteringAction.Builder(point).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
        camera.cameraControl.startFocusAndMetering(action)
    }

    private fun buildPreview(isVideo: Boolean, reportExposure: Boolean, size: Size?): Preview {
        val selector = ResolutionSelector.Builder().setAspectRatioStrategy(
            if (isVideo) AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
            else AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY,
        )
        if (size != null) {
            selector.setResolutionStrategy(
                ResolutionStrategy(size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
            )
        }
        val builder = Preview.Builder().setResolutionSelector(selector.build())
        if (reportExposure) {
            Camera2Interop.Extender(builder).setSessionCaptureCallback(exposureCallback)
        } else {
            onExposure(LiveExposure())
        }
        return builder.build()
    }

    private fun aspect(strategy: AspectRatioStrategy) =
        ResolutionSelector.Builder().setAspectRatioStrategy(strategy).build()

    /** Small 4:3 clip that matches the framing of the Live Photo still. */
    private fun buildMotionCapture(): VideoCapture<Recorder> = VideoCapture.withOutput(
        Recorder.Builder()
            .setAspectRatio(AspectRatio.RATIO_4_3)
            .setQualitySelector(
                QualitySelector.from(Quality.HD, FallbackStrategy.higherQualityOrLowerThan(Quality.HD)),
            )
            .build(),
    )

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
        val bitrate = request.bitrateMbps.takeIf { it > 0 } ?: defaultBitrateMbps(request)
        recorder.setTargetVideoEncodingBitRate(bitrate * 1_000_000)

        val video = VideoCapture.Builder(recorder.build())
            .setVideoStabilizationEnabled(stabilize)
        if (request.fps in frameRates) video.setTargetFrameRate(Range(request.fps, request.fps))
        return video.build()
    }

    private fun defaultBitrateMbps(request: BindRequest): Int {
        val base = when (request.resolution) {
            VideoResolution.HD -> 12
            VideoResolution.FHD -> 24
            VideoResolution.UHD -> 60
        }
        return if (request.fps > 30) base * 3 / 2 else base
    }

    private fun readCapabilities(
        camera: Camera,
        resolutions: List<VideoResolution>,
        frameRates: List<Int>,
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
            focusKind = focusKind(read(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf()),
            aeLockSupported = info.cameraInfoSupportsAeLock(),
            opticalStabilization = read(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
                ?.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) == true,
            evRange = if (exposureState.isExposureCompensationSupported) {
                exposureState.exposureCompensationRange.lower..exposureState.exposureCompensationRange.upper
            } else {
                0..0
            },
            evStep = exposureState.exposureCompensationStep.toFloat(),
        )
    }

    private fun focusKind(modes: IntArray) = when {
        CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE in modes ||
            CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO in modes -> FocusKind.CONTINUOUS
        CameraMetadata.CONTROL_AF_MODE_AUTO in modes || CameraMetadata.CONTROL_AF_MODE_MACRO in modes ->
            FocusKind.SINGLE
        else -> FocusKind.FIXED
    }

    private fun CameraInfo.cameraInfoSupportsAeLock() = Camera2CameraInfo.from(this)
        .getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE) == true

    /** Focuses the centre and stays there until asked again. For lenses without continuous AF. */
    fun refocusCentre(camera: Camera) {
        val centre = SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f)
        val action = FocusMeteringAction.Builder(centre, FocusMeteringAction.FLAG_AF).disableAutoCancel().build()
        camera.cameraControl.startFocusAndMetering(action)
    }

    private val exposureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult,
        ) {
            // The stabilizer needs the timing of every frame.
            processor.exposureNs = result[CaptureResult.SENSOR_EXPOSURE_TIME] ?: 0L
            processor.rollingShutterSkewNs = result[CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW] ?: 0L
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
        const val DEFAULT_FOCAL_RATIO = 0.75
        const val REPORT_INTERVAL_MS = 250L
    }
}
