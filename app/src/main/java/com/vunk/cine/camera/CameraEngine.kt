package com.vunk.cine.camera

import android.content.Context
import android.hardware.camera2.CameraManager
import android.view.Surface
import com.vunk.cine.core.LensModel
import com.vunk.cine.core.OrientationTrack
import com.vunk.cine.core.Stabilizer
import com.vunk.cine.gl.RenderPipeline
import com.vunk.cine.recording.VideoRecorder
import com.vunk.cine.sensor.GyroSource

/**
 * Coordinates camera, gyroscope, renderer and recorder.
 * Callers must serialize start, stop, apply and recording calls.
 */
class CameraEngine(private val context: Context, private val onError: (String) -> Unit) {
    private val manager = context.getSystemService(CameraManager::class.java)
    private val track = OrientationTrack()
    private val gyro = GyroSource(context, track)
    private val controller = CameraController(manager, onError)

    private val surfaceLock = Any()
    private var previewSurface: Surface? = null
    private var pipeline: RenderPipeline? = null
    private var recorder: VideoRecorder? = null

    val hasGyroscope: Boolean get() = gyro.isAvailable

    fun readCapabilities(): CameraCapabilities = CapabilityReader.readRearCamera(manager)

    suspend fun start(settings: CameraSettings, caps: CameraCapabilities) {
        stop()
        try {
            val render = RenderPipeline(
                size = settings.resolution,
                stabilizer = Stabilizer(track, LensModel(caps.focalRatio, caps.sensorOrientation)),
                realtimeTimestamps = caps.realtimeTimestamps,
                exposureInfo = { controller.exposureInfo },
                onError = onError,
            )
            render.settings = settings
            val cameraSurface = synchronized(surfaceLock) {
                pipeline = render
                val input = render.start()
                render.setPreview(previewSurface)
                input
            }
            gyro.start()
            controller.open(cameraSurface, settings, caps)
        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    fun apply(settings: CameraSettings) {
        pipeline?.settings = settings
        controller.update(settings)
    }

    /** Called from the main thread by the SurfaceView callbacks. */
    fun setPreviewSurface(surface: Surface?) = synchronized(surfaceLock) {
        previewSurface = surface
        runCatching { pipeline?.setPreview(surface) }
            .onFailure { onError("Preview gagal: ${it.message}") }
        Unit
    }

    fun startRecording(settings: CameraSettings, withAudio: Boolean, onLimitReached: () -> Unit) {
        val render = checkNotNull(pipeline) { "Kamera belum siap" }
        val clip = VideoRecorder(context)
        val surface = clip.start(settings.resolution, settings.fps, withAudio, onLimitReached)
        try {
            render.setEncoder(surface)
            recorder = clip
        } catch (e: Exception) {
            clip.stop()
            throw e
        }
    }

    /** Returns true when a clip was saved. Safe to call when not recording. */
    fun stopRecording(): Boolean {
        val clip = recorder ?: return false
        recorder = null
        runCatching { pipeline?.setEncoder(null) }
        return clip.stop()
    }

    fun stop() {
        stopRecording()
        controller.close()
        gyro.stop()
        synchronized(surfaceLock) {
            pipeline?.release()
            pipeline = null
        }
    }
}
