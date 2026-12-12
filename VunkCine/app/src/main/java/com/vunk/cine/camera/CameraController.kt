package com.vunk.cine.camera

import android.annotation.SuppressLint
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/** Exposure timing of the most recent frames, used by the stabilizer. */
data class ExposureInfo(val exposureNs: Long = 0, val rollingShutterSkewNs: Long = 0)

/** Owns the Camera2 device and session. */
class CameraController(
    private val manager: CameraManager,
    private val onError: (String) -> Unit,
) {
    @Volatile
    var exposureInfo = ExposureInfo()
        private set

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var target: Surface? = null
    private var caps: CameraCapabilities? = null

    suspend fun open(surface: Surface, settings: CameraSettings, capabilities: CameraCapabilities) {
        val cameraThread = HandlerThread("camera").apply { start() }
        val cameraHandler = Handler(cameraThread.looper)
        thread = cameraThread
        handler = cameraHandler
        target = surface
        caps = capabilities

        val camera = openDevice(capabilities.cameraId, cameraHandler)
        device = camera
        session = createSession(camera, surface, cameraHandler)
        update(settings)
    }

    /** Applies new settings to the running preview. Safe to call when closed. */
    fun update(settings: CameraSettings) {
        val camera = device ?: return
        val current = session ?: return
        val surface = target ?: return
        val capabilities = caps ?: return
        try {
            val request = RequestFactory.build(camera, surface, settings, capabilities)
            current.setRepeatingRequest(request, captureCallback, handler)
        } catch (e: Exception) {
            // CameraAccessException, or IllegalState/Argument when the device rejects a value.
            onError("Pengaturan kamera gagal: ${e.message}")
        }
    }

    fun close() {
        runCatching { session?.close() }
        runCatching { device?.close() }
        session = null
        device = null
        thread?.quitSafely()
        thread = null
        handler = null
    }

    @SuppressLint("MissingPermission") // Checked by the UI before the engine starts.
    private suspend fun openDevice(id: String, handler: Handler): CameraDevice =
        suspendCoroutine { continuation ->
            var resumed = false
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    resumed = true
                    continuation.resume(camera)
                }

                override fun onDisconnected(camera: CameraDevice) = fail(camera, "Kamera terputus")

                override fun onError(camera: CameraDevice, error: Int) = fail(camera, "Error kamera ($error)")

                private fun fail(camera: CameraDevice, message: String) {
                    camera.close()
                    if (resumed) {
                        this@CameraController.onError(message)
                    } else {
                        resumed = true
                        continuation.resumeWithException(IOException(message))
                    }
                }
            }, handler)
        }

    private suspend fun createSession(
        camera: CameraDevice,
        surface: Surface,
        handler: Handler,
    ): CameraCaptureSession = suspendCoroutine { continuation ->
        val callback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) = continuation.resume(session)

            override fun onConfigureFailed(session: CameraCaptureSession) =
                continuation.resumeWithException(IOException("Konfigurasi sesi kamera gagal"))
        }
        camera.createCaptureSession(
            SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR,
                listOf(OutputConfiguration(surface)),
                { handler.post(it) },
                callback,
            ),
        )
    }

    private val captureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult,
        ) {
            exposureInfo = ExposureInfo(
                result[CaptureResult.SENSOR_EXPOSURE_TIME] ?: 0,
                result[CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW] ?: 0,
            )
        }
    }
}
