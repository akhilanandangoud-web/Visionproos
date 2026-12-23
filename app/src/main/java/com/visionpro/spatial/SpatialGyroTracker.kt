package com.visionpro.spatial

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.Surface
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

class SpatialGyroTracker(
    private val context: Context,
    private val onPoseChanged: (yawRad: Float, pitchRad: Float) -> Unit
) : SensorEventListener {

    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotSensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private var baseYaw = 0f
    private var basePitch = 0f
    private var hasBase = false
    private var smoothYaw = 0f
    private var smoothPitch = 0f
    private var emittedYaw = 0f
    private var emittedPitch = 0f
    private var latestRawYaw = 0f
    private var latestRawPitch = 0f
    private var lastEmitMs = 0L

    private val rotMat = FloatArray(9)
    private val remapped = FloatArray(9)
    private val orient = FloatArray(3)

    fun start() { rotSensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) } }
    fun stop() { sm.unregisterListener(this) }

    fun recenter() {
        baseYaw = latestRawYaw; basePitch = latestRawPitch; hasBase = true
        smoothYaw = 0f; smoothPitch = 0f; emittedYaw = 0f; emittedPitch = 0f
        onPoseChanged(0f, 0f)
    }

    @Suppress("DEPRECATION")
    private fun displayRotation(): Int {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return try { wm.defaultDisplay.rotation } catch (_: Throwable) { Surface.ROTATION_90 }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_GAME_ROTATION_VECTOR &&
            event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return

        SensorManager.getRotationMatrixFromVector(rotMat, event.values)
        when (displayRotation()) {
            Surface.ROTATION_90 -> SensorManager.remapCoordinateSystem(rotMat, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_MINUS_Z, remapped)
            Surface.ROTATION_270 -> SensorManager.remapCoordinateSystem(rotMat, SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_Z, remapped)
            else -> SensorManager.remapCoordinateSystem(rotMat, SensorManager.AXIS_X, SensorManager.AXIS_MINUS_Z, remapped)
        }
        SensorManager.getOrientation(remapped, orient)

        latestRawYaw = orient[0]
        latestRawPitch = -orient[1]
        if (!hasBase) { baseYaw = latestRawYaw; basePitch = latestRawPitch; hasBase = true }

        val dYaw = normalizeAngle(latestRawYaw - baseYaw)
        val dPitch = normalizeAngle(latestRawPitch - basePitch)
        smoothYaw += (dYaw - smoothYaw) * 0.25f
        smoothPitch += (dPitch - smoothPitch) * 0.25f

        val now = SystemClock.uptimeMillis()
        if (now - lastEmitMs < 18L) return
        if (abs(smoothYaw - emittedYaw) < 0.0028f && abs(smoothPitch - emittedPitch) < 0.0028f) return
        emittedYaw = smoothYaw
        emittedPitch = smoothPitch
        lastEmitMs = now
        onPoseChanged(emittedYaw, emittedPitch)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    private fun normalizeAngle(a: Float): Float = atan2(sin(a.toDouble()), cos(a.toDouble())).toFloat()
}
