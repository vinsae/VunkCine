package com.lumora.pro.color

/**
 * A 3D lookup table of [size]³ RGB entries, red changing fastest (the .cube order).
 * [domainMin] and [domainMax] are the input values of the first and last entry per channel.
 */
class Lut3D(
    val size: Int,
    val data: FloatArray,
    private val domainMin: FloatArray = floatArrayOf(0f, 0f, 0f),
    private val domainMax: FloatArray = floatArrayOf(1f, 1f, 1f),
) {
    init {
        require(size >= 2 && data.size == size * size * size * 3) { "Ukuran LUT tidak cocok" }
    }

    /** Trilinear lookup of ([r], [g], [b]) into [out]. */
    fun sample(r: Float, g: Float, b: Float, out: FloatArray) {
        val x = position(r, 0)
        val y = position(g, 1)
        val z = position(b, 2)
        val x0 = x.toInt().coerceAtMost(size - 2)
        val y0 = y.toInt().coerceAtMost(size - 2)
        val z0 = z.toInt().coerceAtMost(size - 2)
        val fx = x - x0
        val fy = y - y0
        val fz = z - z0
        val base = ((z0 * size + y0) * size + x0) * 3
        val row = size * 3
        val plane = size * size * 3
        for (channel in 0..2) {
            val i = base + channel
            val near = lerp(lerp(data[i], data[i + 3], fx), lerp(data[i + row], data[i + row + 3], fx), fy)
            val far = lerp(
                lerp(data[i + plane], data[i + plane + 3], fx),
                lerp(data[i + plane + row], data[i + plane + row + 3], fx),
                fy,
            )
            out[channel] = lerp(near, far, fz)
        }
    }

    /**
     * RGBA bytes of a (size*size) by size texture: green selects the row,
     * blue the tile and red the column inside the tile.
     */
    fun toAtlas(): ByteArray {
        val bytes = ByteArray(size * size * size * 4)
        for (b in 0 until size) {
            for (g in 0 until size) {
                for (r in 0 until size) {
                    val from = ((b * size + g) * size + r) * 3
                    val to = (g * size * size + b * size + r) * 4
                    for (channel in 0..2) bytes[to + channel] = toByte(data[from + channel]).toByte()
                    bytes[to + 3] = 255.toByte()
                }
            }
        }
        return bytes
    }

    /** Applies the table to ARGB pixels in place. */
    fun apply(pixels: IntArray, count: Int = pixels.size) {
        val out = FloatArray(3)
        for (i in 0 until count) {
            val pixel = pixels[i]
            sample(
                (pixel shr 16 and 0xFF) / 255f,
                (pixel shr 8 and 0xFF) / 255f,
                (pixel and 0xFF) / 255f,
                out,
            )
            pixels[i] = (pixel and (0xFF shl 24)) or
                (toByte(out[0]) shl 16) or (toByte(out[1]) shl 8) or toByte(out[2])
        }
    }

    private fun position(value: Float, channel: Int): Float {
        val span = domainMax[channel] - domainMin[channel]
        return ((value - domainMin[channel]) / span).coerceIn(0f, 1f) * (size - 1)
    }

    private fun toByte(value: Float) = (value.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}
