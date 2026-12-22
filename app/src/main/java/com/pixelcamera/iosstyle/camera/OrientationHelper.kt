package com.pixelcamera.iosstyle.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlin.math.atan2

/**
 * Tracks subtle device roll angle (degrees) for the iOS Camera horizon level indicator.
 */
@Composable
fun rememberHorizonRollDegrees(): State<Float> {
    val context = LocalContext.current
    val rollState = remember { mutableFloatStateOf(0f) }

    DisposableEffect(context) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val accelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var filtered = 0f
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val x = event.values[0]
                val y = event.values[1]
                // Angle relative to vertical portrait upright
                val rawDeg = Math.toDegrees(atan2(x.toDouble(), y.toDouble())).toFloat()
                filtered = filtered * 0.82f + rawDeg * 0.18f
                rollState.floatValue = filtered
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (accelerometer != null) {
            manager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_UI)
        }
        onDispose {
            manager.unregisterListener(listener)
        }
    }
    return rollState
}
