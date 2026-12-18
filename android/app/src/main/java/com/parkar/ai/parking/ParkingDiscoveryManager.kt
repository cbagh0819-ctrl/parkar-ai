package com.parkar.ai.parking

import com.parkar.ai.domain.availability.ParkingAvailabilityEngine
import com.parkar.ai.domain.model.CommunityReport
import com.parkar.ai.domain.model.DiscoveryOutcome
import com.parkar.ai.domain.model.GeoPoint
import com.parkar.ai.domain.model.LegalityStatus
import com.parkar.ai.domain.model.ParkingZone
import com.parkar.ai.domain.model.SideLaneEntrance
import com.parkar.ai.domain.model.VehicleCategory
import com.parkar.ai.location.LocationTracker
import kotlin.math.roundToInt

/**
 * Automatic Nearest Parking Discovery Manager (`ParkingDiscoveryManager.kt`).
 * Executes progressive radius expansion (`500m -> 1km -> 2km -> 5km -> 10km`), filters strictly
 * by legality & vehicle compatibility, separates unverified nearby locations, and auto-selects
 * the top verified candidate without automatically launching active turn-by-turn navigation.
 */
class ParkingDiscoveryManager(
    private val rulesEngine: ParkingRulesEngine = ParkingRulesEngine(),
    private val availabilityEngine: ParkingAvailabilityEngine = ParkingAvailabilityEngine(),
    private val recommendationEngine: ParkingRecommendationEngine = ParkingRecommendationEngine(rulesEngine, availabilityEngine),
) {
    val supportedRadiiMeters = listOf(500, 1000, 2000, 5000, 10000)

    fun discover(
        userLocation: GeoPoint,
        vehicle: VehicleCategory,
        zones: List<ParkingZone>,
        entrancesById: Map<String, SideLaneEntrance>,
        recentReports: List<CommunityReport> = emptyList(),
        maxRadiusMeters: Int = 2000,
        corridorFilter: String? = null,
        searchQuery: String = "",
        routeDistancesByZoneId: Map<String, Int> = emptyMap(),
    ): DiscoveryOutcome {
        val preFiltered = zones.filter { z ->
            val corrOk = corridorFilter.isNullOrBlank() || corridorFilter == "All" || corridorFilter == "Live GPS" ||
                z.corridor.equals(corridorFilter, ignoreCase = true)
            val qOk = searchQuery.isBlank() ||
                z.name.contains(searchQuery, ignoreCase = true) ||
                z.corridor.contains(searchQuery, ignoreCase = true)
            corrOk && qOk
        }

        val steps = supportedRadiiMeters.filter { it <= maxRadiusMeters }.ifEmpty { listOf(maxRadiusMeters) }
        var effectiveRadius = steps.last()
        var recs = emptyList<com.parkar.ai.domain.model.RecommendationResult>()

        for (r in steps) {
            val withinStep = preFiltered.filter { z ->
                LocationTracker.haversineMeters(userLocation, z.location) <= r
            }
            val candidateRecs = recommendationEngine.recommend(
                userLocation = userLocation,
                vehicle = vehicle,
                zones = withinStep,
                entrancesById = entrancesById,
                recentReports = recentReports,
                routeDistancesByZoneId = routeDistancesByZoneId,
            )
            effectiveRadius = r
            if (candidateRecs.isNotEmpty()) {
                recs = candidateRecs
                break
            }
        }

        val unverified = preFiltered
            .filter { z ->
                LocationTracker.haversineMeters(userLocation, z.location) <= maxRadiusMeters &&
                    rulesEngine.evaluate(z, vehicle).status == LegalityStatus.UNVERIFIED
            }
            .sortedBy { LocationTracker.haversineMeters(userLocation, it.location).roundToInt() }

        val best = recs.firstOrNull()
        val msg = best?.rankingReason ?: "No verified parking found nearby."

        return DiscoveryOutcome(
            searchedRadiusMeters = effectiveRadius,
            bestRecommendation = best,
            alternatives = recs.drop(1),
            unverifiedAlternatives = unverified,
            statusMessage = msg,
        )
    }
}
