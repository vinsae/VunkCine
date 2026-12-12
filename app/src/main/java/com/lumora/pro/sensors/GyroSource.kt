package com.lumora.pro.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import com.lumora.pro.stabilization.OrientationTrack

/** Feeds gyroscope samples into an [OrientationTrack] on a background thread. */
class GyroSource(context: Context, private val track: OrientationTrack) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val gyroscope: Sensor? = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private var thread: HandlerThread? = null

    val isAvailable: Boolean get() = gyroscope != null

    fun start() {
        val sensor = gyroscope ?: return
        if (thread != null) return
        track.clear()
        val sensorThread = HandlerThread("gyro").apply { start() }
        thread = sensorThread
        manager.registerListener(this, sensor, SAMPLING_PERIOD_US, 0, Handler(sensorThread.looper))
    }

    fun stop() {
        manager.unregisterListener(this)
        thread?.quitSafely()
        thread = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        track.addGyroSample(event.timestamp, event.values[0], event.values[1], event.values[2])
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        /** 200 Hz, the fastest rate that needs no extra permission. */
        const val SAMPLING_PERIOD_US = 5_000
    }
}
