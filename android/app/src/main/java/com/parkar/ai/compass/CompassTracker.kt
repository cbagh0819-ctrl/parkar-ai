package com.parkar.ai.compass

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.parkar.ai.domain.model.CompassCalibration
import com.parkar.ai.domain.model.CompassTelemetry
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Deterministic Device Orientation & Compass Smoothing (`CompassTracker.kt`).
 * Handles 0°..360° wraparound arithmetic cleanly and detects missing hardware sensors.
 */
class CompassTracker(
    context: Context? = null,
    private val onCompassChanged: ((CompassTelemetry) -> Unit)? = null,
) : SensorEventListener {

    private val sensorManager = context?.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val gravity = FloatArray(3)
    private val geomagnetic = FloatArray(3)
    private var hasGravity = false
    private var hasMagnet = false
    private var active = false

    val hasHardwareCompass: Boolean
        get() = rotationSensor != null || (accelSensor != null && magnetSensor != null)

    private var state = CompassTelemetry(
        azimuthDeg = 0f,
        pitchDeg = 0f,
        rollDeg = 0f,
        calibration = if (hasHardwareCompass) CompassCalibration.MEDIUM else CompassCalibration.UNAVAILABLE,
        sensorAvailable = hasHardwareCompass,
        updatedAtMs = 0L,
    )

    fun start() {
        val sm = sensorManager ?: return
        if (active) return
        if (!hasHardwareCompass) {
            emit(state.copy(sensorAvailable = false, calibration = CompassCalibration.UNAVAILABLE))
            return
        }
        if (rotationSensor != null) {
            sm.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_UI)
        } else {
            accelSensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
            magnetSensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        }
        active = true
    }

    fun stop() {
        if (!active) return
        sensorManager?.unregisterListener(this)
        active = false
    }

    fun requestCalibration() {
        emit(state.copy(calibration = CompassCalibration.LOW_NEEDS_FIGURE_8, updatedAtMs = System.currentTimeMillis()))
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
            val rotMatrix = FloatArray(9)
            val orientation = FloatArray(3)
            SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
            SensorManager.getOrientation(rotMatrix, orientation)
            applyOrientation(orientation)
            return
        }
        if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            System.arraycopy(event.values, 0, gravity, 0, 3)
            hasGravity = true
        } else if (event.sensor.type == Sensor.TYPE_MAGNETIC_FIELD) {
            System.arraycopy(event.values, 0, geomagnetic, 0, 3)
            hasMagnet = true
        }
        if (hasGravity && hasMagnet) {
            val r = FloatArray(9)
            val i = FloatArray(9)
            if (SensorManager.getRotationMatrix(r, i, gravity, geomagnetic)) {
                val orientation = FloatArray(3)
                SensorManager.getOrientation(r, orientation)
                applyOrientation(orientation)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor?.type == Sensor.TYPE_MAGNETIC_FIELD || sensor?.type == Sensor.TYPE_ROTATION_VECTOR) {
            val cal = when (accuracy) {
                SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> CompassCalibration.HIGH
                SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> CompassCalibration.MEDIUM
                else -> CompassCalibration.LOW_NEEDS_FIGURE_8
            }
            emit(state.copy(calibration = cal))
        }
    }

    private fun applyOrientation(rad: FloatArray) {
        val rawAz = ((Math.toDegrees(rad[0].toDouble()) + 360.0) % 360.0).toFloat()
        val pitch = Math.toDegrees(rad[1].toDouble()).toFloat()
        val roll = Math.toDegrees(rad[2].toDouble()).toFloat()
        val nextAz = smoothHeading(state.azimuthDeg, rawAz, 0.25f)
        emit(
            state.copy(
                azimuthDeg = nextAz,
                pitchDeg = pitch,
                rollDeg = roll,
                sensorAvailable = true,
                updatedAtMs = System.currentTimeMillis(),
            )
        )
    }

    private fun emit(next: CompassTelemetry) {
        state = next
        onCompassChanged?.invoke(next)
    }

    companion object {
        fun normalizeHeadingDeg(deg: Float): Float {
            return ((deg % 360f) + 360f) % 360f
        }

        fun smoothHeading(prevDeg: Float, targetDeg: Float, alpha: Float = 0.25f): Float {
            var delta = normalizeHeadingDeg(targetDeg) - normalizeHeadingDeg(prevDeg)
            if (delta > 180f) delta -= 360f
            if (delta < -180f) delta += 360f
            return normalizeHeadingDeg(prevDeg + delta * alpha)
        }

        /** Signed shortest delta (-180..180): positive means target is to the right. */
        fun signedHeadingDifferenceDeg(currentHeadingDeg: Float, targetBearingDeg: Float): Float {
            return ((targetBearingDeg - currentHeadingDeg + 540f) % 360f) - 180f
        }

        fun absoluteHeadingDifferenceDeg(a: Float, b: Float): Float {
            return abs(signedHeadingDifferenceDeg(a, b))
        }

        fun formatCardinalHeading(deg: Float): String {
            val norm = normalizeHeadingDeg(deg)
            val dirs = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
            val idx = (((norm + 22.5f) % 360f) / 45f).toInt().coerceIn(0, 7)
            return "${dirs[idx]} ${norm.roundToInt()}°"
        }
    }
}
