package com.vunk.cine.gl

import android.graphics.SurfaceTexture
import android.opengl.EGLSurface
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.Surface
import com.vunk.cine.camera.CameraSettings
import com.vunk.cine.camera.ExposureInfo
import com.vunk.cine.camera.StabilizationMode
import com.vunk.cine.core.FrameTiming
import com.vunk.cine.core.Stabilizer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Camera -> SurfaceTexture -> warp -> preview and encoder. Runs on its own GL thread.
 * The public functions block briefly until the GL thread has done the work.
 */
class RenderPipeline(
    private val size: Size,
    private val stabilizer: Stabilizer,
    private val realtimeTimestamps: Boolean,
    private val exposureInfo: () -> ExposureInfo,
    private val onError: (String) -> Unit,
) {
    @Volatile
    var settings = CameraSettings()

    private val thread = HandlerThread("render").apply { start() }
    private val handler = Handler(thread.looper)
    private val stMatrix = FloatArray(16)

    private var egl: EglCore? = null
    private var renderer: WarpRenderer? = null
    private var input: SurfaceTexture? = null
    private var inputSurface: Surface? = null
    private var preview: EGLSurface? = null
    private var encoder: EGLSurface? = null

    /** Returns the surface the camera must render into. */
    fun start(): Surface = runBlockingOnGl {
        val core = EglCore().also { egl = it }
        val warp = WarpRenderer().also { renderer = it }
        val texture = SurfaceTexture(warp.textureId)
        texture.setDefaultBufferSize(size.width, size.height)
        texture.setOnFrameAvailableListener({ drawFrame() }, handler)
        input = texture
        Surface(texture).also { inputSurface = it }
    }

    fun setPreview(surface: Surface?) = runBlockingOnGl {
        val core = egl ?: return@runBlockingOnGl
        preview?.let(core::destroySurface)
        preview = null
        preview = surface?.takeIf { it.isValid }?.let(core::createSurface)
    }

    fun setEncoder(surface: Surface?) = runBlockingOnGl {
        val core = egl ?: return@runBlockingOnGl
        encoder?.let(core::destroySurface)
        encoder = null
        encoder = surface?.let(core::createSurface)
    }

    fun release() {
        runCatching {
            runBlockingOnGl {
                input?.release()
                inputSurface?.release()
                renderer?.release()
                preview?.let { egl?.destroySurface(it) }
                encoder?.let { egl?.destroySurface(it) }
                egl?.release()
                input = null
                egl = null
            }
        }.onFailure { Log.w(TAG, "release", it) }
        thread.quitSafely()
    }

    private fun drawFrame() {
        val core = egl ?: return
        val warp = renderer ?: return
        val texture = input ?: return
        try {
            texture.updateTexImage()
            texture.getTransformMatrix(stMatrix)
            val current = settings
            val timestamp = texture.timestamp
            // Offset between the boot clock (gyro) and the monotonic clock (encoder, audio).
            val clockOffset = SystemClock.elapsedRealtimeNanos() - System.nanoTime()

            if (current.stabilization == StabilizationMode.GYRO) {
                val info = exposureInfo()
                val gyroTime = if (realtimeTimestamps) timestamp else timestamp + clockOffset
                stabilizer.update(
                    FrameTiming(gyroTime, info.exposureNs, info.rollingShutterSkewNs),
                    current.strength,
                )
            } else {
                stabilizer.reset()
                stabilizer.writeIdentity(1.0)
            }
            warp.setMesh(stabilizer.texCoords)

            encoder?.let {
                if (core.makeCurrent(it)) {
                    // Monitoring overlays are never recorded.
                    warp.draw(size.width, size.height, stMatrix, peaking = false, zebra = false)
                    core.setPresentationTime(it, if (realtimeTimestamps) timestamp - clockOffset else timestamp)
                    core.swap(it)
                }
            }
            preview?.let {
                if (core.makeCurrent(it)) {
                    warp.draw(size.width, size.height, stMatrix, current.peaking, current.zebra)
                    core.swap(it)
                }
            }
        } catch (e: RuntimeException) {
            Log.e(TAG, "drawFrame", e)
            onError("Render gagal: ${e.message}")
        }
    }

    private fun <T> runBlockingOnGl(block: () -> T): T {
        var result: Result<T>? = null
        val latch = CountDownLatch(1)
        check(handler.post { result = runCatching(block); latch.countDown() }) { "Thread render sudah berhenti" }
        check(latch.await(TIMEOUT_S, TimeUnit.SECONDS)) { "Thread render tidak merespons" }
        return checkNotNull(result).getOrThrow()
    }

    private companion object {
        const val TAG = "RenderPipeline"
        const val TIMEOUT_S = 3L
    }
}
