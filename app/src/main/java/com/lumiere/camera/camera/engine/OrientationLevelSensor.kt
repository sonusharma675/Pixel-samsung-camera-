package com.lumiere.camera.camera.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.atan2

/**
 * Provides smoothed roll angle for the iPhone-style horizon level indicator
 * and discrete device orientation (0, 90, 180, 270) for accurate EXIF rotation.
 */
class OrientationLevelSensor(
    context: Context,
    private val onUpdate: (rollDegrees: Float, isLevel: Boolean, orientationDegrees: Int) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var smoothedRoll = 0f
    private var lastOrientation = 0

    fun start() {
        accel?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val ax = event.values[0]
        val ay = event.values[1]
        val az = event.values[2]
        // Ignore when phone is held nearly flat facing sky/ground
        val horizMag = kotlin.math.sqrt((ax * ax + ay * ay).toDouble()).toFloat()
        if (horizMag < 3.5f && abs(az) > 8.0f) return

        val rawAngle = Math.toDegrees(atan2(ax.toDouble(), ay.toDouble())).toFloat()
        // Nearest 90° cardinal orientation
        val cardinal = when {
            rawAngle in -45f..45f -> 0
            rawAngle in 45f..135f -> 270
            rawAngle in -135f..-45f -> 90
            else -> 180
        }
        lastOrientation = cardinal

        // Residual roll relative to nearest cardinal axis (-45..+45)
        val nearest = when {
            rawAngle in -45f..45f -> 0f
            rawAngle in 45f..135f -> 90f
            rawAngle in -135f..-45f -> -90f
            rawAngle > 135f -> 180f
            else -> -180f
        }
        val roll = rawAngle - nearest
        smoothedRoll = smoothedRoll * 0.78f + roll * 0.22f
        val isLevel = abs(smoothedRoll) < 1.0f
        onUpdate(smoothedRoll, isLevel, lastOrientation)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
