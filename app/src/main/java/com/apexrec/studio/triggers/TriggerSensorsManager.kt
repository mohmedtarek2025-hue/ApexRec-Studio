package com.apexrec.studio.triggers

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

class TriggerSensorsManager(
    context: Context,
    private val shakeEnabled: Boolean,
    private val shakeSensitivity: Float, // 0.1 (low) .. 1.0 (high)
    private val proximityWaveEnabled: Boolean,
    private val onShakeTriggered: () -> Unit,
    private val onProximityWaveTriggered: () -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val proximitySensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)

    private var lastTriggerTimeMs = 0L
    private var nearTimestampMs = 0L

    fun start() {
        lastTriggerTimeMs = System.currentTimeMillis() + 1500L // Ignore first 1.5s after start
        if (shakeEnabled && accelerometer != null) {
            sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI)
        }
        if (proximityWaveEnabled && proximitySensor != null) {
            sensorManager.registerListener(this, proximitySensor, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    fun stop() {
        runCatching { sensorManager.unregisterListener(this) }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val now = System.currentTimeMillis()
        if (now - lastTriggerTimeMs < 2000L) return

        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val gForce = sqrt((x * x + y * y + z * z).toDouble()).toFloat() / SensorManager.GRAVITY_EARTH
                // Higher sensitivity = lower G threshold (from 3.4G down to 1.85G)
                val threshold = 3.4f - (shakeSensitivity.coerceIn(0.1f, 1.0f) * 1.55f)
                if (gForce >= threshold) {
                    lastTriggerTimeMs = now
                    onShakeTriggered()
                }
            }

            Sensor.TYPE_PROXIMITY -> {
                val maxRange = event.sensor.maximumRange.coerceAtLeast(1f)
                val isNear = event.values[0] < (maxRange * 0.5f)
                if (isNear) {
                    nearTimestampMs = now
                } else if (nearTimestampMs > 0 && (now - nearTimestampMs) in 80L..700L) {
                    nearTimestampMs = 0L
                    lastTriggerTimeMs = now
                    onProximityWaveTriggered()
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
