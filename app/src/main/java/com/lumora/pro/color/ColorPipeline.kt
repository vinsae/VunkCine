package com.lumora.pro.color

import kotlin.math.pow

/** Bakes adjustments and a look into one LUT, so preview, video and photos share the same math. */
object ColorPipeline {
    const val SIZE = 33

    /** @param imported the parsed table for [ColorSettings.importedLut], if any. */
    fun build(settings: ColorSettings, imported: Lut3D?): Lut3D {
        val data = FloatArray(SIZE * SIZE * SIZE * 3)
        val rgb = FloatArray(3)
        val sampled = FloatArray(3)
        var i = 0
        for (b in 0 until SIZE) {
            for (g in 0 until SIZE) {
                for (r in 0 until SIZE) {
                    rgb[0] = r / (SIZE - 1f)
                    rgb[1] = g / (SIZE - 1f)
                    rgb[2] = b / (SIZE - 1f)
                    adjust(rgb, settings.adjustments)
                    if (imported != null) {
                        imported.sample(rgb[0], rgb[1], rgb[2], sampled)
                        sampled.copyInto(rgb)
                    } else {
                        look(rgb, settings.preset)
                    }
                    for (channel in 0..2) data[i++] = rgb[channel].coerceIn(0f, 1f)
                }
            }
        }
        return Lut3D(SIZE, data)
    }

    private fun adjust(c: FloatArray, a: Adjustments) {
        // EV is linear light; the pixels are gamma encoded.
        val gain = 2f.pow(a.exposure / 2.2f)
        c[0] *= gain * (1 + 0.15f * a.temperature)
        c[1] *= gain * (1 - 0.10f * a.tint)
        c[2] *= gain * (1 - 0.15f * a.temperature)
        contrast(c, 1 + 0.5f * a.contrast)
        val l = luma(c).coerceIn(0f, 1f)
        val lift = 0.25f * a.shadows * (1 - l) * (1 - l) + 0.25f * a.highlights * l * l
        for (i in 0..2) c[i] += lift
        saturate(c, 1 + a.saturation)
        for (i in 0..2) c[i] = c[i].coerceIn(0f, 1f)
    }

    private fun look(c: FloatArray, preset: Preset) {
        when (preset) {
            Preset.NATURAL -> Unit
            Preset.CINEMATIC -> {
                saturate(c, 0.9f)
                split(c, shadow = floatArrayOf(-0.04f, 0.01f, 0.05f), highlight = floatArrayOf(0.06f, 0.01f, -0.05f))
                contrast(c, 1.12f)
            }
            Preset.FUJI -> {
                saturate(c, 1.08f)
                split(c, shadow = floatArrayOf(-0.02f, 0.02f, 0.02f), highlight = floatArrayOf(0.02f, 0.01f, -0.02f))
                fade(c, black = 0.02f, white = 0.98f)
            }
            Preset.COOL_FILM -> {
                saturate(c, 0.88f)
                split(c, shadow = floatArrayOf(-0.03f, 0f, 0.05f), highlight = floatArrayOf(-0.02f, 0f, 0.03f))
                fade(c, black = 0.04f, white = 0.96f)
            }
            Preset.WARM_FILM -> {
                saturate(c, 0.95f)
                split(c, shadow = floatArrayOf(0.03f, 0f, -0.02f), highlight = floatArrayOf(0.05f, 0.02f, -0.05f))
                fade(c, black = 0.04f, white = 0.96f)
            }
            Preset.MONOCHROME -> {
                saturate(c, 0f)
                contrast(c, 1.1f)
            }
        }
    }

    private fun luma(c: FloatArray) = 0.2126f * c[0] + 0.7152f * c[1] + 0.0722f * c[2]

    private fun contrast(c: FloatArray, amount: Float) {
        for (i in 0..2) c[i] = (c[i] - 0.5f) * amount + 0.5f
    }

    private fun saturate(c: FloatArray, amount: Float) {
        val l = luma(c)
        for (i in 0..2) c[i] = l + (c[i] - l) * amount
    }

    /** Tints dark and bright tones differently. */
    private fun split(c: FloatArray, shadow: FloatArray, highlight: FloatArray) {
        val l = luma(c).coerceIn(0f, 1f)
        // Both weights fade out at pure black and white, which stay neutral.
        val dark = 4 * l * (1 - l) * (1 - l)
        val bright = 4 * l * l * (1 - l)
        for (i in 0..2) c[i] += shadow[i] * dark * 2 + highlight[i] * bright * 2
    }

    private fun fade(c: FloatArray, black: Float, white: Float) {
        for (i in 0..2) c[i] = black + c[i].coerceIn(0f, 1f) * (white - black)
    }
}
