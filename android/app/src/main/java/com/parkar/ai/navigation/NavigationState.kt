package com.parkar.ai.navigation

import com.parkar.ai.domain.model.GeoPoint
import com.parkar.ai.domain.model.ParkingZone
import com.parkar.ai.domain.model.RouteStepItem

enum class NavigationPhase {
    IDLE,
    ON_ROUTE,
    APPROACHING_TURN,
    OFF_ROUTE_REROUTING,
    NEAR_DESTINATION,
    ARRIVED,
}

data class NavigationState(
    val isNavigating: Boolean = false,
    val targetZone: ParkingZone? = null,
    val destinationPoint: GeoPoint? = null,
    val phase: NavigationPhase = NavigationPhase.IDLE,
    val routeWaypoints: List<GeoPoint> = emptyList(),
    val snappedLocation: GeoPoint? = null,
    val remainingRouteMeters: Int = 0,
    val remainingEtaMinutes: Int? = null,
    val currentSpeedMps: Float = 0f,
    val nextInstruction: String = "Select a parking zone to begin",
    val isStraightLineApprox: Boolean = true,
    val modeNotice: String? = null,
    val offRouteDistanceMeters: Int = 0,
    val steps: List<RouteStepItem> = emptyList(),
    val gpsAccuracyWarning: String? = null,
    val startedAtMs: Long = 0L,
)
