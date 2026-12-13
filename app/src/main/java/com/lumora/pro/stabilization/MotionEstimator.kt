package com.lumora.pro.stabilization

import kotlin.math.abs

/** How far the picture content moved between two frames, in pixels of the analysed image. */
data class Motion(val dx: Float, val dy: Float)

/**
 * Measures camera shake from the pictures themselves, for phones without a gyroscope.
 *
 * The image is split into blocks; each block is reduced to a column and a row profile that
 * is matched against the previous frame. The median over blocks ignores moving subjects.
 * Not thread safe.
 */
class MotionEstimator(private val width: Int, private val height: Int) {
    private class Profiles(val columns: FloatArray, val rows: FloatArray)

    private var previous: List<Profiles>? = null

    fun reset() {
        previous = null
    }

    /**
     * @param luma brightness 0..255, row by row, width * height values
     * @return motion since the previous call, or null when it cannot be measured
     */
    fun next(luma: IntArray): Motion? {
        require(luma.size == width * height) { "Ukuran gambar analisis salah" }
        val current = profiles(luma)
        val before = previous
        previous = current
        if (before == null) return null

        val dx = median(current.indices.mapNotNull { shift(before[it].columns, current[it].columns) })
        val dy = median(current.indices.mapNotNull { shift(before[it].rows, current[it].rows) })
        return if (dx == null || dy == null) null else Motion(dx, dy)
    }

    /** Gradient profiles per block, which do not react to overall brightness changes. */
    private fun profiles(luma: IntArray): List<Profiles> {
        val blockWidth = width / BLOCK_COLUMNS
        val blockHeight = height / BLOCK_ROWS
        val result = ArrayList<Profiles>(BLOCK_COLUMNS * BLOCK_ROWS)
        for (blockY in 0 until BLOCK_ROWS) {
            for (blockX in 0 until BLOCK_COLUMNS) {
                val columns = FloatArray(blockWidth)
                val rows = FloatArray(blockHeight)
                for (y in 0 until blockHeight) {
                    val start = (blockY * blockHeight + y) * width + blockX * blockWidth
                    for (x in 0 until blockWidth) {
                        val value = luma[start + x]
                        columns[x] += value.toFloat() / blockHeight
                        rows[y] += value.toFloat() / blockWidth
                    }
                }
                result += Profiles(gradient(columns), gradient(rows))
            }
        }
        return result
    }

    private fun gradient(values: FloatArray) = FloatArray(values.size - 1) { values[it + 1] - values[it] }

    /** @return s such that current[i] matches before[i - s], or null if the block is unusable. */
    private fun shift(before: FloatArray, current: FloatArray): Float? {
        var texture = 0f
        for (value in current) texture += abs(value)
        if (texture / current.size < MIN_TEXTURE) return null

        val range = minOf(SEARCH_RANGE, current.size / 3)
        val costs = FloatArray(range * 2 + 1)
        var best = 0
        for (index in costs.indices) {
            val s = index - range
            var sum = 0f
            var count = 0
            for (i in maxOf(0, s) until minOf(current.size, current.size + s)) {
                sum += abs(current[i] - before[i - s])
                count++
            }
            costs[index] = sum / count
            if (costs[index] < costs[best]) best = index
        }
        // A best match at the edge means the real shift is probably beyond it.
        if (best == 0 || best == costs.lastIndex) return null

        val left = costs[best - 1]
        val right = costs[best + 1]
        val curve = left - 2 * costs[best] + right
        val fraction = if (curve > 0f) (0.5f * (left - right) / curve).coerceIn(-0.5f, 0.5f) else 0f
        return best - range + fraction
    }

    private fun median(values: List<Float>): Float? {
        if (values.size < MIN_BLOCKS) return null
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
    }

    private companion object {
        const val BLOCK_COLUMNS = 3
        const val BLOCK_ROWS = 4
        const val SEARCH_RANGE = 12
        const val MIN_BLOCKS = 3
        const val MIN_TEXTURE = 0.6f
    }
}
