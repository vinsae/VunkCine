package com.lumora.pro.stabilization

import kotlin.math.exp

/**
 * Low-pass filter over the camera path. Small shakes are smoothed strongly;
 * large deliberate moves (pans) are followed faster.
 */
class PathSmoother {
    private var virtual: Quaternion? = null
    private var lastNs = 0L

    fun next(actual: Quaternion, timestampNs: Long, tauSeconds: Double, maxAngleRad: Double): Quaternion {
        val previous = virtual
        val dt = (timestampNs - lastNs) / 1e9
        lastNs = timestampNs
        if (previous == null || dt <= 0 || dt > MAX_GAP_S) {
            virtual = actual
            return actual
        }
        val ratio = previous.angleTo(actual) / maxAngleRad
        val tau = tauSeconds / (1 + 4 * ratio * ratio)
        return previous.slerp(actual, 1 - exp(-dt / tau)).also { virtual = it }
    }

    /** Stores the orientation actually used after crop limiting, to avoid wind-up. */
    fun commit(used: Quaternion) {
        virtual = used
    }

    fun reset() {
        virtual = null
        lastNs = 0L
    }

    private companion object {
        const val MAX_GAP_S = 0.5
    }
}
