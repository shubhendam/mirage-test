package com.example.mirage_app

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Phone orientation in portrait. [pitchDeg] is how far the back camera points below the horizon
 * (0 = upright, 90 = looking at the floor); [rollDeg] is the sideways lean.
 */
data class Tilt(val pitchDeg: Float, val rollDeg: Float)

private const val SMOOTHING = 0.25f

/** Live phone tilt from the gravity sensor (accelerometer as fallback); null until the first reading. */
@Composable
fun rememberDeviceTilt(): State<Tilt?> {
    val context = LocalContext.current
    val tilt = remember { mutableStateOf<Tilt?>(null) }
    DisposableEffect(context) {
        val manager = context.getSystemService(SensorManager::class.java)
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val up = FloatArray(3)
        var primed = false
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                // At rest both sensors report the "up" direction in device axes (x right, y top, z out of the screen).
                for (i in 0..2) up[i] = if (primed) up[i] + SMOOTHING * (event.values[i] - up[i]) else event.values[i]
                primed = true
                val (x, y, z) = up
                val norm = sqrt(x * x + y * y + z * z)
                if (norm < 0.1f) return
                tilt.value = Tilt(
                    pitchDeg = Math.toDegrees(asin((z / norm).toDouble())).toFloat(),
                    rollDeg = Math.toDegrees(atan2(x.toDouble(), y.toDouble())).toFloat(),
                )
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (manager != null && sensor != null) {
            manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        }
        onDispose { manager?.unregisterListener(listener) }
    }
    return tilt
}
