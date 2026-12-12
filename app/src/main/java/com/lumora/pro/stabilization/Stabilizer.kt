package com.lumora.pro.stabilization

/**
 * @param focalRatio focal length divided by the sensor's long side
 * @param sensorOrientation CameraCharacteristics.SENSOR_ORIENTATION of the rear camera (90 or 270)
 */
data class LensModel(val focalRatio: Double, val sensorOrientation: Int)

data class FrameTiming(val timestampNs: Long, val exposureNs: Long, val rollingShutterSkewNs: Long)

enum class StabilizerStrength(val tauSeconds: Double, val crop: Double) {
    LOW(0.25, 1.10),
    MEDIUM(0.6, 1.15),
    HIGH(1.2, 1.25),
}

/**
 * Builds a warp mesh that re-projects each camera frame onto a smoothed camera path,
 * correcting rolling shutter row by row.
 *
 * Coordinates: the app is locked to landscape (ROTATION_90). Output (s, t) has t pointing down.
 * The source image is portrait-upright (u, v), v pointing down, as produced by the
 * SurfaceTexture transform. Output maps to source as u = 1 - t, v = s.
 *
 * Not thread safe: use from the GL thread only.
 */
class Stabilizer(private val track: OrientationTrack, private val lens: LensModel) {

    /** Source coordinates, two floats per vertex, bottom-left origin (GL convention). */
    val texCoords = FloatArray((COLUMNS + 1) * (ROWS + 1) * 2)

    private val smoother = PathSmoother()
    private val rowOrientation = Array(ROWS + 1) { Quaternion.IDENTITY }
    private val matrices = Array(ROWS + 1) { DoubleArray(9) }
    private val focal = lens.focalRatio

    init {
        writeIdentity(1.0)
    }

    fun reset() = smoother.reset()

    /** Unstabilized mapping, optionally cropped. */
    fun writeIdentity(zoom: Double) {
        matrices.forEach { Quaternion.IDENTITY.toMatrix(it) }
        writeMesh(zoom)
    }

    fun update(timing: FrameTiming, strength: StabilizerStrength) {
        val start = timing.timestampNs + timing.exposureNs / 2
        val midNs = start + timing.rollingShutterSkewNs / 2
        val actual = track.orientationAt(midNs) ?: return writeIdentity(strength.crop)

        for (row in 0..ROWS) {
            val t = row.toDouble() / ROWS
            // Sensor readout runs top to bottom for 90, bottom to top for 270.
            val readout = if (lens.sensorOrientation == 270) 1 - t else t
            val rowNs = start + (readout * timing.rollingShutterSkewNs).toLong()
            rowOrientation[row] = track.orientationAt(rowNs) ?: actual
        }

        // Largest rotation that the crop margin can hide, approximately.
        val maxAngle = (strength.crop - 1) * 0.5 / (focal * strength.crop)
        var virtual = smoother.next(actual, midNs, strength.tauSeconds, maxAngle)

        if (!apply(virtual, strength.crop)) {
            var low = 0.0 // fraction of the way from virtual to actual
            var high = 1.0
            repeat(SEARCH_STEPS) {
                val mid = (low + high) / 2
                if (apply(virtual.slerp(actual, mid), strength.crop)) high = mid else low = mid
            }
            virtual = virtual.slerp(actual, high)
            apply(virtual, strength.crop)
        }
        smoother.commit(virtual)
    }

    /** Writes the mesh for [virtual] and reports whether it stays inside the source frame. */
    private fun apply(virtual: Quaternion, zoom: Double): Boolean {
        for (row in 0..ROWS) {
            val relative = rowOrientation[row].conjugate() * virtual
            val m = matrices[row]
            relative.toMatrix(m)
            // Camera axes (right, down, forward) are device axes (x, -y, -z).
            m[1] = -m[1]; m[2] = -m[2]; m[3] = -m[3]; m[6] = -m[6]
        }
        return writeMesh(zoom)
    }

    private fun writeMesh(zoom: Double): Boolean {
        var inside = true
        var i = 0
        for (row in 0..ROWS) {
            val t = row.toDouble() / ROWS
            val m = matrices[row]
            val x = (0.5 - t) * ASPECT / zoom / focal
            for (column in 0..COLUMNS) {
                val s = column.toDouble() / COLUMNS
                val y = (s - 0.5) / zoom / focal
                val rx = m[0] * x + m[1] * y + m[2]
                val ry = m[3] * x + m[4] * y + m[5]
                val rz = m[6] * x + m[7] * y + m[8]
                val u = focal * rx / rz / ASPECT + 0.5
                val v = focal * ry / rz + 0.5
                if (u < -EPSILON || u > 1 + EPSILON || v < -EPSILON || v > 1 + EPSILON) inside = false
                texCoords[i++] = u.coerceIn(0.0, 1.0).toFloat()
                texCoords[i++] = (1 - v.coerceIn(0.0, 1.0)).toFloat()
            }
        }
        return inside
    }

    companion object {
        const val COLUMNS = 32
        const val ROWS = 18
        private const val ASPECT = 9.0 / 16.0 // source width / height
        private const val SEARCH_STEPS = 8
        private const val EPSILON = 1e-6
    }
}
