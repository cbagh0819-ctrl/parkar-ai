package com.parkar.ai.ar

import com.parkar.ai.compass.CompassTracker
import com.parkar.ai.domain.model.GeoPoint
import com.parkar.ai.location.LocationTracker
import kotlin.math.roundToInt

data class ArGuidanceState(
    val distanceMeters: Int,
    val destinationBearingDeg: Float,
    val headingOffsetDeg: Float,
    val turnGuidance: String,
    val arrived: Boolean,
)

/**
 * Deterministic AR Navigation Geometry & Bearing Engine (`ARNavigationEngine.kt`).
 * Never pretends VPS world-locked precision when GPS/Compass alone are active.
 */
class ARNavigationEngine {

    fun computeGuidance(
        driverLocation: GeoPoint,
        compassHeadingDeg: Float,
        destination: GeoPoint,
        arrivalThresholdMeters: Int = 20,
    ): ArGuidanceState {
        val distM = LocationTracker.haversineMeters(driverLocation, destination).roundToInt()
        val bearing = LocationTracker.initialBearingDeg(driverLocation, destination)
        val offset = CompassTracker.signedHeadingDifferenceDeg(compassHeadingDeg, bearing)
        val arrived = distM <= arrivalThresholdMeters

        val turn = when {
            arrived -> "Arrived at Entrance"
            offset in -18f..18f -> "Continue Straight"
            offset in 18f..65f -> "Bear Right"
            offset > 65f -> "Turn Right"
            offset in -65f..-18f -> "Bear Left"
            else -> "Turn Left"
        }

        return ArGuidanceState(
            distanceMeters = distM,
            destinationBearingDeg = bearing,
            headingOffsetDeg = offset,
            turnGuidance = turn,
            arrived = arrived,
        )
    }
}
