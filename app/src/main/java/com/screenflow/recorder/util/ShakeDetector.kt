package com.screenflow.recorder.util

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

/**
 * Erkennt kraeftiges Schuetteln des Geraets, um die Aufnahme zu stoppen,
 * ohne die Benachrichtigungsleiste herunterziehen zu muessen.
 */
class ShakeDetector(
    context: Context,
    private val onShake: () -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var lastShakeTimeMs = 0L
    private var shakeCount = 0

    fun start() {
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
        shakeCount = 0
    }

    override fun onSensorChanged(event: SensorEvent) {
        val gX = event.values[0] / SensorManager.GRAVITY_EARTH
        val gY = event.values[1] / SensorManager.GRAVITY_EARTH
        val gZ = event.values[2] / SensorManager.GRAVITY_EARTH
        val gForce = sqrt(gX * gX + gY * gY + gZ * gZ)

        if (gForce > SHAKE_THRESHOLD_G) {
            val now = System.currentTimeMillis()
            if (now - lastShakeTimeMs > SHAKE_RESET_WINDOW_MS) {
                shakeCount = 0
            }
            if (now - lastShakeTimeMs > SHAKE_DEBOUNCE_MS) {
                lastShakeTimeMs = now
                shakeCount++
                if (shakeCount >= REQUIRED_SHAKES) {
                    shakeCount = 0
                    onShake()
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        private const val SHAKE_THRESHOLD_G = 2.4f
        private const val SHAKE_DEBOUNCE_MS = 220L
        private const val SHAKE_RESET_WINDOW_MS = 1200L
        private const val REQUIRED_SHAKES = 2
    }
}
