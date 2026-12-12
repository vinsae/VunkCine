package com.lumora.pro.stabilization

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Unit quaternion. An orientation maps device coordinates to world coordinates. */
data class Quaternion(val w: Double, val x: Double, val y: Double, val z: Double) {

    operator fun times(o: Quaternion) = Quaternion(
        w * o.w - x * o.x - y * o.y - z * o.z,
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
    )

    fun conjugate() = Quaternion(w, -x, -y, -z)

    fun normalized(): Quaternion {
        val n = sqrt(w * w + x * x + y * y + z * z)
        return if (n < 1e-12) IDENTITY else Quaternion(w / n, x / n, y / n, z / n)
    }

    fun dot(o: Quaternion) = w * o.w + x * o.x + y * o.y + z * o.z

    /** Rotation angle in radians between two orientations. */
    fun angleTo(o: Quaternion): Double = 2.0 * acos(abs(dot(o)).coerceAtMost(1.0))

    fun slerp(to: Quaternion, t: Double): Quaternion {
        var d = dot(to)
        // q and -q are the same rotation; take the shorter arc.
        val end = if (d < 0) Quaternion(-to.w, -to.x, -to.y, -to.z) else to
        d = abs(d)
        val a: Double
        val b: Double
        if (d > 0.9995) {
            a = 1 - t
            b = t
        } else {
            val theta = acos(d)
            a = sin((1 - t) * theta) / sin(theta)
            b = sin(t * theta) / sin(theta)
        }
        return Quaternion(
            a * w + b * end.w, a * x + b * end.x, a * y + b * end.y, a * z + b * end.z,
        ).normalized()
    }

    /** Row-major 3x3 rotation matrix written into [out]. */
    fun toMatrix(out: DoubleArray) {
        out[0] = 1 - 2 * (y * y + z * z); out[1] = 2 * (x * y - w * z); out[2] = 2 * (x * z + w * y)
        out[3] = 2 * (x * y + w * z); out[4] = 1 - 2 * (x * x + z * z); out[5] = 2 * (y * z - w * x)
        out[6] = 2 * (x * z - w * y); out[7] = 2 * (y * z + w * x); out[8] = 1 - 2 * (x * x + y * y)
    }

    companion object {
        val IDENTITY = Quaternion(1.0, 0.0, 0.0, 0.0)

        fun fromRotationVector(rx: Double, ry: Double, rz: Double): Quaternion {
            val angle = sqrt(rx * rx + ry * ry + rz * rz)
            if (angle < 1e-9) return IDENTITY
            val s = sin(angle / 2) / angle
            return Quaternion(cos(angle / 2), rx * s, ry * s, rz * s)
        }
    }
}
