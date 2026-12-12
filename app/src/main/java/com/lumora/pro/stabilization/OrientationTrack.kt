package com.lumora.pro.stabilization

/**
 * Integrates gyroscope samples and keeps a short history so the orientation
 * at any camera timestamp can be looked up. Thread safe.
 */
class OrientationTrack(private val capacity: Int = 512) {
    private val times = LongArray(capacity)
    private val values = Array(capacity) { Quaternion.IDENTITY }
    private var size = 0
    private var head = 0 // next write position

    @Synchronized
    fun addGyroSample(timestampNs: Long, wx: Float, wy: Float, wz: Float) {
        var orientation = Quaternion.IDENTITY
        if (size > 0) {
            val last = index(size - 1)
            val dt = (timestampNs - times[last]) / 1e9
            if (dt <= 0) return
            orientation = values[last]
            // A long gap means lost samples: hold the orientation instead of guessing.
            if (dt < MAX_GAP_S) {
                orientation = (orientation * Quaternion.fromRotationVector(wx * dt, wy * dt, wz * dt)).normalized()
            }
        }
        times[head] = timestampNs
        values[head] = orientation
        head = (head + 1) % capacity
        if (size < capacity) size++
    }

    /** Interpolated orientation, clamped to the recorded range. Null while empty. */
    @Synchronized
    fun orientationAt(timestampNs: Long): Quaternion? {
        if (size == 0) return null
        if (timestampNs <= times[index(0)]) return values[index(0)]
        if (timestampNs >= times[index(size - 1)]) return values[index(size - 1)]
        var low = 0
        var high = size - 1
        while (high - low > 1) {
            val mid = (low + high) / 2
            if (times[index(mid)] <= timestampNs) low = mid else high = mid
        }
        val a = index(low)
        val b = index(high)
        val t = (timestampNs - times[a]).toDouble() / (times[b] - times[a])
        return values[a].slerp(values[b], t)
    }

    @Synchronized
    fun clear() {
        size = 0
        head = 0
    }

    /** Maps logical position (0 = oldest) to ring buffer position. */
    private fun index(i: Int) = (head - size + i + capacity) % capacity

    private companion object {
        const val MAX_GAP_S = 0.1
    }
}
