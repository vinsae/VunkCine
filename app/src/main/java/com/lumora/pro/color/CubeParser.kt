package com.lumora.pro.color

/** Reads Adobe/Resolve .cube 3D LUT files. */
object CubeParser {
    private const val MAX_SIZE = 65
    private val SPACES = Regex("\\s+")

    /** @throws IllegalArgumentException with a readable reason when the file is not a usable 3D LUT. */
    fun parse(lines: Sequence<String>): Lut3D {
        var size = 0
        var data = FloatArray(0)
        var filled = 0
        var min = floatArrayOf(0f, 0f, 0f)
        var max = floatArrayOf(1f, 1f, 1f)

        lines.forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val parts = line.split(SPACES)
            when (parts[0].uppercase()) {
                "TITLE" -> Unit
                "LUT_1D_SIZE" -> throw IllegalArgumentException("LUT 1D tidak didukung")
                "LUT_3D_SIZE" -> {
                    size = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    require(size in 2..MAX_SIZE) { "LUT_3D_SIZE harus 2..$MAX_SIZE" }
                    data = FloatArray(size * size * size * 3)
                }
                "DOMAIN_MIN" -> min = triple(parts.drop(1))
                "DOMAIN_MAX" -> max = triple(parts.drop(1))
                else -> {
                    require(size > 0) { "LUT_3D_SIZE tidak ditemukan" }
                    require(filled < data.size) { "Data LUT terlalu banyak" }
                    triple(parts).copyInto(data, filled)
                    filled += 3
                }
            }
        }
        require(size > 0) { "Bukan file .cube 3D" }
        require(filled == data.size) { "Data LUT tidak lengkap (${filled / 3} dari ${data.size / 3})" }
        require((0..2).all { max[it] > min[it] }) { "DOMAIN tidak valid" }
        return Lut3D(size, data, min, max)
    }

    private fun triple(parts: List<String>): FloatArray {
        require(parts.size == 3) { "Baris LUT tidak valid" }
        return FloatArray(3) { index ->
            requireNotNull(parts[index].toFloatOrNull()?.takeIf { it.isFinite() }) { "Angka tidak valid" }
        }
    }
}
