package com.lumora.pro.color

/** Manual grade. All values are -1..1 except [exposure], which is in EV (-2..2). */
data class Adjustments(
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
)

enum class Preset(val label: String) {
    NATURAL("Natural"),
    CINEMATIC("Cinematic"),
    FUJI("Fuji Inspired"),
    COOL_FILM("Cool Film"),
    WARM_FILM("Warm Film"),
    MONOCHROME("Monochrome"),
}

data class ColorSettings(
    val enabled: Boolean = false,
    /** True records the look into video files; false only shows it on screen. */
    val bake: Boolean = false,
    val preset: Preset = Preset.NATURAL,
    /** File name of an imported .cube; replaces [preset] when set. */
    val importedLut: String? = null,
    val adjustments: Adjustments = Adjustments(),
)
