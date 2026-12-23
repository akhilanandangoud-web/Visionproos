package com.visionpro.spatial

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

class SpatialGyroTracker(
    context: Context,
    private val onPoseChanged: (yawRad: Float, pitchRad: Float) -> Unit
) : SensorEventListener {

    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotSensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private var baseYaw = 0f
    private var basePitch = 0f
    private var hasBase = false
    private var smoothYaw = 0f
    private var smoothPitch = 0f
    private var latestRawYaw = 0f
    private var latestRawPitch = 0f

    private val rotMat = FloatArray(9)
    private val remapped = FloatArray(9)
    private val orient = FloatArray(3)

    fun start() { rotSensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) } }
    fun stop() { sm.unregisterListener(this) }

    fun recenter() {
        baseYaw = latestRawYaw; basePitch = latestRawPitch; hasBase = true
        smoothYaw = 0f; smoothPitch = 0f
        onPoseChanged(0f, 0f)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
        SensorManager.getRotationMatrixFromVector(rotMat, event.values)
        SensorManager.remapCoordinateSystem(rotMat, SensorManager.AXIS_X, SensorManager.AXIS_Z, remapped)
        SensorManager.getOrientation(remapped, orient)

        latestRawYaw = orient[0]
        latestRawPitch = orient[1]
        if (!hasBase) { baseYaw = latestRawYaw; basePitch = latestRawPitch; hasBase = true }

        val dYaw = normalizeAngle(latestRawYaw - baseYaw)
        val dPitch = normalizeAngle(latestRawPitch - basePitch)
        smoothYaw += (dYaw - smoothYaw) * 0.16f
        smoothPitch += (dPitch - smoothPitch) * 0.16f
        onPoseChanged(smoothYaw, smoothPitch)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    private fun normalizeAngle(a: Float): Float = atan2(sin(a.toDouble()), cos(a.toDouble())).toFloat()
}
