package com.parkar.ai.ar

import com.parkar.ai.domain.model.ArAvailabilityStatus
import com.parkar.ai.domain.model.ArTrackingStatus
import com.parkar.ai.domain.model.CompassCalibration
import com.parkar.ai.domain.model.CompassTelemetry
import com.parkar.ai.domain.model.LocationTelemetry

data class FallbackDecision(
    val shouldUseMapFallback: Boolean,
    val shouldUseScreenSpaceArrow: Boolean,
    val reason: String?,
)

/**
 * Evaluates ARCore, GPS accuracy, and Compass reliability (`ARFallbackManager.kt`).
 * Automatically degrades AR to Screen-Space Guidance or Map Navigation whenever accuracy is insufficient.
 */
class ARFallbackManager {

    fun evaluate(
        arStatus: ArTrackingStatus,
        location: LocationTelemetry,
        compass: CompassTelemetry,
    ): FallbackDecision {
        if (location.lat == null || location.lng == null) {
            return FallbackDecision(
                shouldUseMapFallback = true,
                shouldUseScreenSpaceArrow = false,
                reason = "Waiting for GPS location — use Map View or set location manually.",
            )
        }
        val acc = location.accuracyMeters
        if (acc != null && acc > 65f) {
            return FallbackDecision(
                shouldUseMapFallback = true,
                shouldUseScreenSpaceArrow = false,
                reason = "Low GPS accuracy (±${acc.toInt()}m) — map navigation recommended.",
            )
        }
        if (!compass.sensorAvailable) {
            return FallbackDecision(
                shouldUseMapFallback = true,
                shouldUseScreenSpaceArrow = false,
                reason = "Compass sensor unavailable on device — using map navigation.",
            )
        }
        if (compass.calibration == CompassCalibration.LOW_NEEDS_FIGURE_8) {
            return FallbackDecision(
                shouldUseMapFallback = false,
                shouldUseScreenSpaceArrow = true,
                reason = "Low compass accuracy — move phone in figure-8 motion or switch to Map.",
            )
        }
        if (arStatus.availability != ArAvailabilityStatus.SUPPORTED_INSTALLED || !arStatus.isSessionRunning || !arStatus.isTrackingGood) {
            return FallbackDecision(
                shouldUseMapFallback = false,
                shouldUseScreenSpaceArrow = true,
                reason = "ARCore unavailable or tracking paused — Camera + Screen-Space Compass arrow active.",
            )
        }
        return FallbackDecision(
            shouldUseMapFallback = false,
            shouldUseScreenSpaceArrow = false,
            reason = null,
        )
    }
}
