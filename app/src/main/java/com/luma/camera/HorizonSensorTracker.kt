package com.luma.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import java.io.Closeable
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.PI

/**
 * Tracks device roll in display coordinates for the real-time horizon-lock renderer.
 * The class only supplies orientation data; image rotation/cropping is performed by
 * the GPU output pipeline so the same correction can be applied to preview and video.
 */
internal class HorizonSensorTracker(
    context: Context,
    private val onRollChanged: (Float) -> Unit
) : SensorEventListener, Closeable {

    private val appContext = context.applicationContext
    private val sensorManager =
        appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    @Volatile
    private var rollDegrees = 0f
    private var smoothedRoll = Float.NaN
    private var running = false

    val isSupported: Boolean
        get() = rotationSensor != null

    fun currentRollDegrees(): Float = rollDegrees

    @Synchronized
    fun start(): Boolean {
        if (running) return true
        val sensor = rotationSensor ?: return false
        running = sensorManager.registerListener(
            this,
            sensor,
            SensorManager.SENSOR_DELAY_GAME
        )
        return running
    }

    @Synchronized
    fun stop() {
        if (!running) return
        sensorManager.unregisterListener(this, rotationSensor)
        running = false
        smoothedRoll = Float.NaN
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return

        val rotation = FloatArray(9)
        val displayRotation = displayRotation()
        SensorManager.getRotationMatrixFromVector(rotation, event.values)

        val remapped = FloatArray(9)
        val axes = when (displayRotation) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        if (!SensorManager.remapCoordinateSystem(rotation, axes.first, axes.second, remapped)) {
            return
        }

        val radians = atan2(remapped[7], remapped[8])
        val rawDegrees = normalizeDegrees((radians * 180.0 / PI).toFloat())
        val previous = smoothedRoll
        val next = if (previous.isNaN()) rawDegrees else {
            val delta = normalizeDegrees(rawDegrees - previous)
            normalizeDegrees(previous + delta * SMOOTHING)
        }

        smoothedRoll = next
        if (previous.isNaN() || abs(normalizeDegrees(next - previous)) >= CHANGE_THRESHOLD_DEGREES) {
            rollDegrees = next
            onRollChanged(next)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun displayRotation(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            appContext.display?.rotation ?: Surface.ROTATION_0
        } else {
            @Suppress("DEPRECATION")
            (appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                .defaultDisplay.rotation
        }
    }

    override fun close() = stop()

    private fun normalizeDegrees(value: Float): Float {
        var result = value % 360f
        if (result > 180f) result -= 360f
        if (result < -180f) result += 360f
        return result
    }

    private companion object {
        const val SMOOTHING = 0.22f
        const val CHANGE_THRESHOLD_DEGREES = 0.05f
    }
}
