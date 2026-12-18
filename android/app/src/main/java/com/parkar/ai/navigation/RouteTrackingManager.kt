package com.parkar.ai.navigation

import com.parkar.ai.domain.model.GeoPoint
import com.parkar.ai.domain.model.RouteStepItem
import com.parkar.ai.location.LocationTracker
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class PolylineProgressResult(
    val snappedPoint: GeoPoint,
    val remainingMetersAlongPolyline: Int,
    val lateralDeviationMeters: Int,
    val closestSegmentIndex: Int,
)

/**
 * Geometric Polyline Snap & Remaining-Route Progress Tracker (`RouteTrackingManager.kt`).
 * Measures progress strictly along actual route segments (never pretending straight-line GPS
 * equals route distance) and suppresses GPS jitter before triggering reroute events.
 */
class RouteTrackingManager(
    private val offRouteThresholdMeters: Double = 45.0,
    private val arrivalRadiusMeters: Double = 25.0,
    private val consecutiveOffRouteRequired: Int = 2,
) {
    private var consecutiveOffRouteSamples = 0
    private var lastRerouteRequestMs = 0L

    fun reset() {
        consecutiveOffRouteSamples = 0
        lastRerouteRequestMs = 0L
    }

    fun evaluateProgress(
        currentLocation: GeoPoint,
        accuracyMeters: Float?,
        speedMps: Float,
        waypoints: List<GeoPoint>,
        steps: List<RouteStepItem>,
        isStraightLineApprox: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): Triple<NavigationPhase, PolylineProgressResult, Boolean> {
        if (waypoints.size < 2) {
            val snap = PolylineProgressResult(currentLocation, 0, 0, 0)
            return Triple(NavigationPhase.IDLE, snap, false)
        }

        val progress = computePolylineProgress(currentLocation, waypoints)
        val destination = waypoints.last()
        val distToDestM = LocationTracker.haversineMeters(currentLocation, destination)

        // Arrival guard: require reliable GPS accuracy (never falsely arrive with poor GPS lock alone)
        val accuracyReliableForArrival = accuracyMeters == null || accuracyMeters <= 32f
        if (distToDestM <= arrivalRadiusMeters && accuracyReliableForArrival) {
            consecutiveOffRouteSamples = 0
            return Triple(NavigationPhase.ARRIVED, progress, false)
        }

        // Ignore off-route spikes when GPS fix is noisy (> 35m uncertainty) or when using fallback straight line
        val accuracyOkForDeviation = accuracyMeters == null || accuracyMeters <= 35f
        if (!isStraightLineApprox && accuracyOkForDeviation && progress.lateralDeviationMeters > offRouteThresholdMeters) {
            consecutiveOffRouteSamples++
            val canReroute = consecutiveOffRouteSamples >= consecutiveOffRouteRequired &&
                (nowMs - lastRerouteRequestMs) >= 12_000L
            if (canReroute) {
                lastRerouteRequestMs = nowMs
                consecutiveOffRouteSamples = 0
            }
            return Triple(NavigationPhase.OFF_ROUTE_REROUTING, progress, canReroute)
        }

        if (progress.remainingMetersAlongPolyline <= 65) {
            consecutiveOffRouteSamples = 0
            return Triple(NavigationPhase.NEAR_DESTINATION, progress, false)
        }

        consecutiveOffRouteSamples = 0
        val nextStepDist = steps.firstOrNull()?.distanceMeters ?: 999
        val phase = if (nextStepDist <= 40 || progress.remainingMetersAlongPolyline <= 120) {
            NavigationPhase.APPROACHING_TURN
        } else {
            NavigationPhase.ON_ROUTE
        }
        return Triple(phase, progress, false)
    }

    fun estimateEtaMinutes(remainingMeters: Int, currentSpeedMps: Float, fallbackMinutes: Int?): Int? {
        if (remainingMeters <= 15) return 1
        val effectiveSpeed = when {
            currentSpeedMps > 2.0f -> currentSpeedMps.toDouble()
            else -> 5.5 // Urban 20 km/h average fallback ONLY when active route exists
        }
        val secs = (remainingMeters / effectiveSpeed).roundToInt()
        val mins = max(1, (secs + 29) / 60)
        return fallbackMinutes?.takeIf { currentSpeedMps <= 1.0f } ?: mins
    }

    companion object {
        /**
         * Snaps [point] onto the closest segment of [polyline] in local tangent-plane meters
         * and returns lateral deviation + cumulative remaining length along remaining segments.
         */
        fun computePolylineProgress(point: GeoPoint, polyline: List<GeoPoint>): PolylineProgressResult {
            if (polyline.isEmpty()) return PolylineProgressResult(point, 0, 0, 0)
            if (polyline.size == 1) {
                val d = LocationTracker.haversineMeters(point, polyline[0]).roundToInt()
                return PolylineProgressResult(polyline[0], d, d, 0)
            }

            val refLatRad = Math.toRadians(point.lat)
            val mPerLat = 111320.0
            val mPerLng = (111320.0 * cos(refLatRad)).coerceAtLeast(20000.0)

            fun toXY(p: GeoPoint): Pair<Double, Double> =
                ((p.lng - point.lng) * mPerLng) to ((p.lat - point.lat) * mPerLat)

            var bestIdx = 0
            var bestDistM = Double.MAX_VALUE
            var bestProjGeo = polyline[0]
            var bestFrac = 0.0

            for (i in 0 until polyline.size - 1) {
                val a = polyline[i]
                val b = polyline[i + 1]
                val (ax, ay) = toXY(a)
                val (bx, by) = toXY(b)
                val abx = bx - ax
                val aby = by - ay
                val abLenSq = abx * abx + aby * aby
                val t = if (abLenSq > 1e-6) {
                    (((-ax) * abx + (-ay) * aby) / abLenSq).coerceIn(0.0, 1.0)
                } else 0.0
                val px = ax + t * abx
                val py = ay + t * aby
                val d = sqrt(px * px + py * py)
                if (d < bestDistM) {
                    bestDistM = d
                    bestIdx = i
                    bestFrac = t
                    bestProjGeo = GeoPoint(
                        lat = a.lat + t * (b.lat - a.lat),
                        lng = a.lng + t * (b.lng - a.lng),
                    )
                }
            }

            var remainingM = LocationTracker.haversineMeters(bestProjGeo, polyline[bestIdx + 1])
            for (k in (bestIdx + 1) until (polyline.size - 1)) {
                remainingM += LocationTracker.haversineMeters(polyline[k], polyline[k + 1])
            }
            // Add half of short direct segment fallback smoothness if snapped cleanly
            if (bestFrac < 0.0 && remainingM < 0.0) remainingM = 0.0

            return PolylineProgressResult(
                snappedPoint = bestProjGeo,
                remainingMetersAlongPolyline = remainingM.roundToInt(),
                lateralDeviationMeters = bestDistM.roundToInt(),
                closestSegmentIndex = bestIdx,
            )
        }
    }
}
