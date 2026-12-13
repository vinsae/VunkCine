package com.lumora.pro.effects

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGLSurface
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import com.lumora.pro.sensors.GyroSource
import com.lumora.pro.stabilization.ImageStabilizer
import com.lumora.pro.stabilization.MotionEstimator
import com.lumora.pro.stabilization.FrameTiming
import com.lumora.pro.stabilization.LensModel
import com.lumora.pro.stabilization.OrientationTrack
import com.lumora.pro.stabilization.Stabilizer
import com.lumora.pro.stabilization.StabilizerStrength
import java.util.concurrent.Executor

/** What the gyro stabilizer needs to know about the bound camera. */
data class GyroConfig(val lens: LensModel, val realtimeTimestamps: Boolean)

/** A LUT ready for upload. */
class LutImage(val atlas: ByteArray, val size: Int)

/**
 * GL stage between the camera and its outputs (preview and video encoder), where
 * stabilization (gyro or image based) and the color LUT are applied. All GL work runs on one private thread.
 */
class CameraProcessor(context: Context, private val onError: (String) -> Unit) : SurfaceProcessor {
    /** Null disables stabilization. */
    @Volatile
    var gyroConfig: GyroConfig? = null
        private set

    @Volatile
    var strength = StabilizerStrength.LOW

    @Volatile
    var zoom = 1f

    @Volatile
    var exposureNs = 0L

    @Volatile
    var rollingShutterSkewNs = 0L

    /** Null draws the camera colors unchanged. */
    @Volatile
    var lut: LutImage? = null

    /** False when the current binding must not show the LUT. */
    @Volatile
    var lutAllowed = false

    /** Stabilize by analysing the pictures, for phones without a gyroscope. */
    @Volatile
    var imageStabilization = false

    private var uploadedLut: LutImage? = null
    private var sampler: MotionSampler? = null
    private val estimator = MotionEstimator(MotionSampler.WIDTH, MotionSampler.HEIGHT)
    private val imageStabilizer = ImageStabilizer()
    private var lastTimestamp = 0L
    private val track = OrientationTrack()
    private val gyro = GyroSource(context, track)
    private val stabilizer = Stabilizer(track)

    private val thread = HandlerThread("lumora-gl").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }

    // GL state, touched only on the GL thread.
    private var egl: EglCore? = null
    private var renderer: FrameRenderer? = null
    private val outputs = mutableMapOf<SurfaceOutput, EGLSurface>()
    private val stMatrix = FloatArray(16)
    private val inverseSt = FloatArray(16)
    private val outputMatrix = FloatArray(16)
    private val coords = FloatArray(FrameRenderer.VERTEX_COUNT * 2)
    private val point = FloatArray(4)
    private val source = FloatArray(4)
    private val mapped = DoubleArray(2)

    val hasGyroscope: Boolean get() = gyro.isAvailable

    fun setGyro(config: GyroConfig?) {
        gyroConfig = config
        if (config != null) gyro.start() else gyro.stop()
    }

    /** Stops the sensor while the app is in the background. */
    fun pause() = gyro.stop()

    fun resume() {
        if (gyroConfig != null) gyro.start()
    }

    /** A new effect wrapping this processor, for one camera binding. */
    fun createEffect(targets: Int): CameraEffect = object : CameraEffect(
        targets,
        executor,
        this@CameraProcessor,
        { error -> onError("Efek kamera gagal: ${error.message}") },
    ) {}

    override fun onInputSurface(request: SurfaceRequest) {
        try {
            val warp = ensureGl()
            val textureId = warp.createTexture()
            val texture = SurfaceTexture(textureId)
            val width = request.resolution.width
            val height = request.resolution.height
            texture.setDefaultBufferSize(width, height)
            val surface = Surface(texture)
            // Portrait aspect of the source: short side over long side.
            val aspect = minOf(width, height).toDouble() / maxOf(width, height)
            texture.setOnFrameAvailableListener({ drawFrame(it, textureId, aspect) }, handler)
            stabilizer.reset()
            estimator.reset()
            imageStabilizer.reset()
            request.provideSurface(surface, executor) {
                texture.setOnFrameAvailableListener(null)
                texture.release()
                surface.release()
                warp.deleteTexture(textureId)
            }
        } catch (e: RuntimeException) {
            Log.e(TAG, "onInputSurface", e)
            request.willNotProvideSurface()
            onError("Render gagal: ${e.message}")
        }
    }

    override fun onOutputSurface(surfaceOutput: SurfaceOutput) {
        try {
            ensureGl()
            val core = checkNotNull(egl)
            val surface = surfaceOutput.getSurface(executor) {
                outputs.remove(surfaceOutput)?.let(core::destroySurface)
                surfaceOutput.close()
            }
            outputs[surfaceOutput] = core.createSurface(surface)
        } catch (e: RuntimeException) {
            Log.e(TAG, "onOutputSurface", e)
            surfaceOutput.close()
            onError("Output kamera gagal: ${e.message}")
        }
    }

    fun release() {
        gyro.stop()
        handler.post {
            outputs.forEach { (output, surface) ->
                egl?.destroySurface(surface)
                output.close()
            }
            outputs.clear()
            sampler?.release()
            sampler = null
            renderer?.release()
            egl?.release()
            renderer = null
            egl = null
            thread.quitSafely()
        }
    }

    private fun ensureGl(): FrameRenderer {
        renderer?.let { return it }
        uploadedLut = null
        egl = EglCore()
        return FrameRenderer().also { renderer = it }
    }

    private fun drawFrame(texture: SurfaceTexture, textureId: Int, aspect: Double) {
        val core = egl ?: return
        val warp = renderer ?: return
        try {
            texture.updateTexImage()
            texture.getTransformMatrix(stMatrix)
            val timestamp = texture.timestamp
            val invertible = Matrix.invertM(inverseSt, 0, stMatrix, 0)
            val config = gyroConfig?.takeIf { invertible }
            if (config != null) updateStabilizer(config, timestamp, aspect)
            val fromImage = imageStabilization && invertible && analyseMotion(core, textureId, timestamp)

            val wanted = lut.takeIf { lutAllowed }
            if (wanted !== uploadedLut) {
                warp.setLut(wanted?.atlas, wanted?.size ?: 0)
                uploadedLut = wanted
            }

            outputs.forEach { (output, surface) ->
                output.updateTransformMatrix(outputMatrix, stMatrix)
                buildCoords(gyroPath = config != null, imagePath = fromImage)
                if (core.makeCurrent(surface)) {
                    warp.draw(textureId, coords, output.size.width, output.size.height)
                    core.setPresentationTime(surface, timestamp)
                    core.swap(surface)
                }
            }
        } catch (e: RuntimeException) {
            Log.e(TAG, "drawFrame", e)
        }
    }

    /** Measures this frame before drawing it, so the correction has no lag. */
    private fun analyseMotion(core: EglCore, textureId: Int, timestamp: Long): Boolean = try {
        core.makeOffscreenCurrent()
        val reader = sampler ?: MotionSampler().also { sampler = it }
        val motion = estimator.next(reader.read(textureId, stMatrix))
        val seconds = (timestamp - lastTimestamp) / 1e9
        lastTimestamp = timestamp
        imageStabilizer.update(
            (motion?.dx ?: 0f) / MotionSampler.WIDTH,
            (motion?.dy ?: 0f) / MotionSampler.HEIGHT,
            seconds,
            strength,
        )
        true
    } catch (e: RuntimeException) {
        Log.e(TAG, "analyseMotion", e)
        imageStabilization = false
        onError("Stabilisasi dari gambar tidak bisa jalan di HP ini")
        false
    }

    private fun updateStabilizer(config: GyroConfig, timestamp: Long, aspect: Double) {
        // The gyroscope uses the boot clock; some cameras use the monotonic clock instead.
        val offset = if (config.realtimeTimestamps) 0 else SystemClock.elapsedRealtimeNanos() - System.nanoTime()
        val lens = config.lens.copy(focalRatio = config.lens.focalRatio * zoom)
        stabilizer.update(
            FrameTiming(timestamp + offset, exposureNs, rollingShutterSkewNs),
            strength,
            lens,
            aspect,
        )
    }

    /** Texture coordinates of every grid vertex for the output described by [outputMatrix]. */
    private fun buildCoords(gyroPath: Boolean, imagePath: Boolean) {
        val crop = strength.crop.toFloat()
        var i = 0
        for (row in 0..FrameRenderer.GRID) {
            for (column in 0..FrameRenderer.GRID) {
                point[0] = column.toFloat() / FrameRenderer.GRID
                point[1] = row.toFloat() / FrameRenderer.GRID
                point[2] = 0f
                point[3] = 1f
                Matrix.multiplyMV(source, 0, outputMatrix, 0, point, 0)
                if (gyroPath || imagePath) {
                    // Into the portrait-upright space, warp there, and back.
                    Matrix.multiplyMV(point, 0, inverseSt, 0, source, 0)
                    if (gyroPath) {
                        stabilizer.map(point[0].toDouble(), 1.0 - point[1], mapped)
                        point[0] = mapped[0].toFloat()
                        point[1] = (1.0 - mapped[1]).toFloat()
                    } else {
                        // A smaller window that moves with the content, in the sampler's space.
                        point[0] = ((point[0] - 0.5f) / crop + 0.5f + imageStabilizer.offsetX).coerceIn(0f, 1f)
                        point[1] = ((point[1] - 0.5f) / crop + 0.5f + imageStabilizer.offsetY).coerceIn(0f, 1f)
                    }
                    Matrix.multiplyMV(source, 0, stMatrix, 0, point, 0)
                }
                coords[i++] = source[0]
                coords[i++] = source[1]
            }
        }
    }

    private companion object {
        const val TAG = "CameraProcessor"
    }
}
