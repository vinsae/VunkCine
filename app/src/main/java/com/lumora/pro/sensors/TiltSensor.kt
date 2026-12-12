package com.lumora.pro.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

/**
 * Reports how the phone is held: the capture rotation, and the roll angle in degrees
 * (both null when the phone lies flat and a horizon makes no sense).
 */
class TiltSensor(
    context: Context,
    private val onTilt: (rotation: Int?, levelDegrees: Float?) -> Unit,
) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var x = 0f
    private var y = 0f
    private var z = 0f

    fun start() {
        sensor?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    fun stop() = manager.unregisterListener(this)

    override fun onSensorChanged(event: SensorEvent) {
        // Low-pass filter to remove hand shake from the gravity estimate.
        x += SMOOTHING * (event.values[0] - x)
        y += SMOOTHING * (event.values[1] - y)
        z += SMOOTHING * (event.values[2] - z)

        if (abs(z) > FLAT_THRESHOLD) {
            onTilt(null, null)
            return
        }
        val angle = Math.toDegrees(atan2(x, y).toDouble()).toFloat()
        val quadrant = (angle / 90f).roundToInt()
        val rotation = when (Math.floorMod(quadrant, 4)) {
            0 -> Surface.ROTATION_0
            1 -> Surface.ROTATION_90
            2 -> Surface.ROTATION_180
            else -> Surface.ROTATION_270
        }
        onTilt(rotation, angle)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        const val SMOOTHING = 0.2f
        const val FLAT_THRESHOLD = 8.5f
    }
}
