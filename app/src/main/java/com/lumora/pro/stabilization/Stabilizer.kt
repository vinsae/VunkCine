package com.lumora.pro.stabilization

/**
 * @param focalRatio focal length divided by the sensor's long side, including digital zoom
 * @param sensorOrientation CameraCharacteristics.SENSOR_ORIENTATION of the rear camera (90 or 270)
 */
data class LensModel(val focalRatio: Double, val sensorOrientation: Int)

data class FrameTiming(val timestampNs: Long, val exposureNs: Long, val rollingShutterSkewNs: Long)

enum class StabilizerStrength(val label: String, val tauSeconds: Double, val crop: Double) {
    LOW("Ringan", 0.25, 1.10),
    MEDIUM("Sedang", 0.6, 1.15),
    HIGH("Kuat", 1.2, 1.25),
}

/**
 * Re-projects each camera frame onto a smoothed camera path, correcting rolling shutter.
 * All coordinates are in the portrait-upright source image: u to the right, v down, 0..1.
 *
 * Not thread safe: use from one thread.
 */
class Stabilizer(private val track: OrientationTrack) {
    private val smoother = PathSmoother()
    private val rowOrientation = Array(ROWS + 1) { Quaternion.IDENTITY }
    private val matrices = Array(ROWS + 1) { DoubleArray(9) }
    private val probe = DoubleArray(2)

    private var lens = LensModel(0.75, 90)
    private var aspect = 9.0 / 16.0
    private var zoom = 1.0

    init {
        matrices.forEach { Quaternion.IDENTITY.toMatrix(it) }
    }

    fun reset() = smoother.reset()

    /**
     * Prepares the mapping for one frame.
     * @param sourceAspect portrait width divided by height
     */
    fun update(timing: FrameTiming, strength: StabilizerStrength, lens: LensModel, sourceAspect: Double) {
        this.lens = lens
        aspect = sourceAspect
        zoom = strength.crop

        val start = timing.timestampNs + timing.exposureNs / 2
        val midNs = start + timing.rollingShutterSkewNs / 2
        val actual = track.orientationAt(midNs)
        if (actual == null) {
            matrices.forEach { Quaternion.IDENTITY.toMatrix(it) }
            return
        }
        for (row in 0..ROWS) {
            val rowNs = start + timing.rollingShutterSkewNs * row / ROWS
            rowOrientation[row] = track.orientationAt(rowNs) ?: actual
        }

        // Largest rotation that the crop margin can hide, approximately.
        val maxAngle = (strength.crop - 1) * 0.5 / (lens.focalRatio * strength.crop)
        var virtual = smoother.next(actual, midNs, strength.tauSeconds, maxAngle)

        if (!apply(virtual)) {
            var low = 0.0 // fraction of the way from virtual to actual
            var high = 1.0
            repeat(SEARCH_STEPS) {
                val mid = (low + high) / 2
                if (apply(virtual.slerp(actual, mid))) high = mid else low = mid
            }
            virtual = virtual.slerp(actual, high)
            apply(virtual)
        }
        smoother.commit(virtual)
    }

    /**
     * Writes into [out] the source point to sample for the output point ([u], [v]).
     * Returns false if that point fell outside the frame and was clamped.
     */
    fun map(u: Double, v: Double, out: DoubleArray): Boolean {
        val focal = lens.focalRatio
        val x = (u - 0.5) * aspect / zoom / focal
        val y = (v - 0.5) / zoom / focal
        // Sensor rows run along portrait u: right to left for 90, left to right for 270.
        val sourceU = (u - 0.5) / zoom + 0.5
        val readout = if (lens.sensorOrientation == 270) sourceU else 1 - sourceU
        val m = matrices[(readout * ROWS + 0.5).toInt().coerceIn(0, ROWS)]

        val rz = m[6] * x + m[7] * y + m[8]
        val su = focal * (m[0] * x + m[1] * y + m[2]) / rz / aspect + 0.5
        val sv = focal * (m[3] * x + m[4] * y + m[5]) / rz + 0.5
        out[0] = su.coerceIn(0.0, 1.0)
        out[1] = sv.coerceIn(0.0, 1.0)
        return su >= -EPSILON && su <= 1 + EPSILON && sv >= -EPSILON && sv <= 1 + EPSILON
    }

    /** Builds the row matrices for [virtual] and reports whether the frame border stays inside. */
    private fun apply(virtual: Quaternion): Boolean {
        for (row in 0..ROWS) {
            val m = matrices[row]
            (rowOrientation[row].conjugate() * virtual).toMatrix(m)
            // Camera axes (right, down, forward) are device axes (x, -y, -z).
            m[1] = -m[1]; m[2] = -m[2]; m[3] = -m[3]; m[6] = -m[6]
        }
        for (i in 0..BORDER_SAMPLES) {
            val p = i.toDouble() / BORDER_SAMPLES
            if (!map(p, 0.0, probe) || !map(p, 1.0, probe) || !map(0.0, p, probe) || !map(1.0, p, probe)) {
                return false
            }
        }
        return true
    }

    private companion object {
        const val ROWS = 18
        const val BORDER_SAMPLES = 8
        const val SEARCH_STEPS = 8
        const val EPSILON = 1e-6
    }
}
