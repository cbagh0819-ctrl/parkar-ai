package com.parkar.ai.navigation

import android.content.Context
import com.parkar.ai.domain.model.GeoPoint
import com.parkar.ai.domain.model.LiveRouteOutput
import com.parkar.ai.domain.model.LocationTelemetry
import com.parkar.ai.domain.model.ParkingZone

/**
 * Coordinates active live turn-by-turn navigation lifecycle (`LiveNavigationManager.kt`).
 * Starts NavigationForegroundService only on explicit navigation start, snaps progress along
 * the polyline, handles off-route triggers, and confirms arrival strictly on reliable GPS.
 */
class LiveNavigationManager(private val context: Context? = null) {

    val routeTracker = RouteTrackingManager()
    var state: NavigationState = NavigationState()
        private set

    fun startNavigation(
        zone: ParkingZone,
        destinationEntrance: GeoPoint,
        route: LiveRouteOutput,
        currentLocation: LocationTelemetry,
    ): NavigationState {
        routeTracker.reset()
        val accWarning = if ((currentLocation.accuracyMeters ?: 0f) > 35f) {
            "Poor GPS accuracy (±${currentLocation.accuracyMeters?.toInt()}m) — route progress may lag."
        } else null

        state = NavigationState(
            isNavigating = true,
            targetZone = zone,
            destinationPoint = destinationEntrance,
            phase = NavigationPhase.ON_ROUTE,
            routeWaypoints = route.waypoints.ifEmpty {
                val origin = GeoPoint(currentLocation.lat ?: zone.location.lat, currentLocation.lng ?: zone.location.lng)
                listOf(origin, destinationEntrance)
            },
            remainingRouteMeters = route.distanceMeters,
            remainingEtaMinutes = route.estimatedMinutes,
            currentSpeedMps = currentLocation.speedMetersPerSec,
            nextInstruction = route.turnInstruction,
            isStraightLineApprox = route.isStraightLineApprox,
            modeNotice = route.modeNotice,
            steps = route.steps,
            gpsAccuracyWarning = accWarning,
            startedAtMs = System.currentTimeMillis(),
        )
        context?.let {
            NavigationForegroundService.startOrUpdate(
                it,
                title = "${zone.name} (${route.distanceMeters}m)",
                subtitle = route.turnInstruction,
            )
        }
        return state
    }

    fun updateRouteAfterReroute(route: LiveRouteOutput): NavigationState {
        if (!state.isNavigating) return state
        state = state.copy(
            routeWaypoints = route.waypoints,
            remainingRouteMeters = route.distanceMeters,
            remainingEtaMinutes = route.estimatedMinutes,
            nextInstruction = route.turnInstruction,
            steps = route.steps,
            isStraightLineApprox = route.isStraightLineApprox,
            modeNotice = route.modeNotice,
            phase = NavigationPhase.ON_ROUTE,
        )
        return state
    }

    /**
     * Updates active navigation state from fresh GPS location.
     * Returns `Pair(updatedState, needsRerouteFromBackend)`.
     */
    fun onLocationUpdate(loc: LocationTelemetry): Pair<NavigationState, Boolean> {
        val current = state
        if (!current.isNavigating || loc.lat == null || loc.lng == null) {
            return current to false
        }

        val pt = GeoPoint(loc.lat, loc.lng)
        val (phase, progress, shouldReroute) = routeTracker.evaluateProgress(
            currentLocation = pt,
            accuracyMeters = loc.accuracyMeters,
            speedMps = loc.speedMetersPerSec,
            waypoints = current.routeWaypoints,
            steps = current.steps,
            isStraightLineApprox = current.isStraightLineApprox,
        )

        val eta = if (current.isStraightLineApprox) {
            null
        } else {
            routeTracker.estimateEtaMinutes(progress.remainingMetersAlongPolyline, loc.speedMetersPerSec, current.remainingEtaMinutes)
        }

        val inst = when (phase) {
            NavigationPhase.ARRIVED -> "You have reached the parking entrance."
            NavigationPhase.OFF_ROUTE_REROUTING -> "Rerouting..."
            NavigationPhase.NEAR_DESTINATION -> "Turn into ${current.targetZone?.name ?: "side lane"} entrance"
            else -> current.steps.firstOrNull()?.instruction ?: current.nextInstruction
        }

        val accWarning = if ((loc.accuracyMeters ?: 0f) > 35f) {
            "Low GPS accuracy (±${loc.accuracyMeters?.toInt()}m) — move away from tall cover if route drifts."
        } else null

        val next = current.copy(
            phase = phase,
            snappedLocation = progress.snappedPoint,
            remainingRouteMeters = progress.remainingMetersAlongPolyline,
            remainingEtaMinutes = eta,
            currentSpeedMps = loc.speedMetersPerSec,
            nextInstruction = inst,
            offRouteDistanceMeters = progress.lateralDeviationMeters,
            gpsAccuracyWarning = accWarning,
        )
        state = next

        context?.let { ctx ->
            if (phase == NavigationPhase.ARRIVED) {
                NavigationForegroundService.startOrUpdate(
                    ctx,
                    title = "Arrived: ${current.targetZone?.name ?: "Parking"}",
                    subtitle = "Tap 'I Parked Here' to confirm your spot",
                )
            } else {
                NavigationForegroundService.startOrUpdate(
                    ctx,
                    title = "${progress.remainingMetersAlongPolyline}m • ${eta?.let { "$it min" } ?: "Approx"}",
                    subtitle = inst,
                )
            }
        }
        return next to shouldReroute
    }

    fun stopNavigation(): NavigationState {
        routeTracker.reset()
        context?.let { NavigationForegroundService.stop(it) }
        state = NavigationState()
        return state
    }
}
