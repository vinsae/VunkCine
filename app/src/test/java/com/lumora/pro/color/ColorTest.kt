package com.lumora.pro.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ColorTest {
    private val out = FloatArray(3)

    /** A 2-point table that swaps red and blue. */
    private val swapCube = """
        # comment
        TITLE "swap"
        LUT_3D_SIZE 2
        0 0 0
        0 0 1
        0 1 0
        0 1 1
        1 0 0
        1 0 1
        1 1 0
        1 1 1
    """.trimIndent()

    @Test
    fun parsesAndInterpolatesACube() {
        val lut = CubeParser.parse(swapCube.lineSequence())
        lut.sample(0.25f, 0.5f, 0.75f, out)
        assertEquals(0.75f, out[0], 1e-5f)
        assertEquals(0.5f, out[1], 1e-5f)
        assertEquals(0.25f, out[2], 1e-5f)
    }

    @Test
    fun rejectsIncompleteOr1dTables() {
        assertThrows(IllegalArgumentException::class.java) {
            CubeParser.parse(sequenceOf("LUT_3D_SIZE 2", "0 0 0"))
        }
        assertThrows(IllegalArgumentException::class.java) { CubeParser.parse(sequenceOf("LUT_1D_SIZE 16")) }
    }

    @Test
    fun naturalWithoutAdjustmentsIsIdentity() {
        val lut = ColorPipeline.build(ColorSettings(), null)
        lut.sample(0.2f, 0.4f, 0.9f, out)
        assertEquals(0.2f, out[0], 1e-4f)
        assertEquals(0.4f, out[1], 1e-4f)
        assertEquals(0.9f, out[2], 1e-4f)
    }

    @Test
    fun monochromeRemovesColor() {
        val lut = ColorPipeline.build(ColorSettings(preset = Preset.MONOCHROME), null)
        lut.sample(1f, 0f, 0f, out)
        assertEquals(out[0], out[1], 1e-5f)
        assertEquals(out[1], out[2], 1e-5f)
    }

    @Test
    fun atlasPutsBlueInTilesAndGreenInRows() {
        val lut = CubeParser.parse(swapCube.lineSequence())
        val atlas = lut.toAtlas()
        // r=1, g=0, b=0 is column 1 of row 0; the swapped color is blue.
        assertEquals(listOf(0, 0, 255, 255), (4..7).map { atlas[it].toInt() and 0xFF })
    }

    @Test
    fun appliesToArgbPixels() {
        val pixels = intArrayOf(0xFFFF0000.toInt())
        CubeParser.parse(swapCube.lineSequence()).apply(pixels)
        assertEquals(0xFF0000FF.toInt(), pixels[0])
    }
}
