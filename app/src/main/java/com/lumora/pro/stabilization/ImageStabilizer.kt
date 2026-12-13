package com.lumora.pro.stabilization

import kotlin.math.exp

/**
 * Turns measured motion into a crop window offset: quick shake is cancelled, while slow
 * movement such as a pan is followed. Offsets are fractions of the frame.
 */
class ImageStabilizer {
    var offsetX = 0f
        private set
    var offsetY = 0f
        private set

    fun reset() {
        offsetX = 0f
        offsetY = 0f
    }

    /**
     * @param dx content motion since the last frame as a fraction of the frame width
     * @param dy the same for the height
     */
    fun update(dx: Float, dy: Float, dtSeconds: Double, strength: StabilizerStrength) {
        // The window follows the content, then eases back towards the centre.
        val keep = exp(-dtSeconds.coerceIn(0.0, MAX_STEP_S) / strength.tauSeconds).toFloat()
        // The window cannot leave the frame.
        val limit = (0.5 * (1 - 1 / strength.crop)).toFloat()
        offsetX = ((offsetX + dx) * keep).coerceIn(-limit, limit)
        offsetY = ((offsetY + dy) * keep).coerceIn(-limit, limit)
    }

    private companion object {
        const val MAX_STEP_S = 0.2
    }
}
