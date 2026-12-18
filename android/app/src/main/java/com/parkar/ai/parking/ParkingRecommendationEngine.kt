package com.parkar.ai.parking

import com.parkar.ai.compass.CompassTracker
import com.parkar.ai.domain.availability.ParkingAvailabilityEngine
import com.parkar.ai.domain.model.AvailabilityState
import com.parkar.ai.domain.model.CommunityReport
import com.parkar.ai.domain.model.GeoPoint
import com.parkar.ai.domain.model.LegalityStatus
import com.parkar.ai.domain.model.ParkingZone
import com.parkar.ai.domain.model.RecommendationResult
import com.parkar.ai.domain.model.ScannerBearingCandidate
import com.parkar.ai.domain.model.SideLaneEntrance
import com.parkar.ai.domain.model.VehicleCategory
import com.parkar.ai.location.LocationTracker
import java.util.Calendar
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Intelligent Parking Selection Algorithm (`ParkingRecommendationEngine.kt`) matching Section 8:
 * Mandatory eligibility checks (`LEGAL_VERIFIED` + compatible vehicle + schedule + not blocked + not full)
 * cannot be bypassed by numerical score.
 *
 * Weights for verified candidates:
 * - 40% actual route distance (or straight-line fallback when offline, explicitly labeled)
 * - 25% availability evidence freshness
 * - 20% availability confidence
 * - 10% route / lane accessibility
 * -  5% source reliability
 */
class ParkingRecommendationEngine(
    private val rulesEngine: ParkingRulesEngine = ParkingRulesEngine(),
    private val availabilityEngine: ParkingAvailabilityEngine = ParkingAvailabilityEngine(),
) {

    fun recommend(
        userLocation: GeoPoint,
        vehicle: VehicleCategory,
        zones: List<ParkingZone>,
        entrancesById: Map<String, SideLaneEntrance>,
        recentReports: List<CommunityReport> = emptyList(),
        routeDistancesByZoneId: Map<String, Int> = emptyMap(),
        nowMs: Long = System.currentTimeMillis(),
        hourOfDay24: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
    ): List<RecommendationResult> {
        val out = mutableListOf<RecommendationResult>()

        for (zone in zones) {
            val entrance = entrancesById[zone.entranceId] ?: continue
            val legality = rulesEngine.evaluate(zone, vehicle, nowMs, hourOfDay24)

            if (legality.status != LegalityStatus.LEGAL_VERIFIED) continue

            val availability = availabilityEngine.evaluate(zone, recentReports, nowMs)
            if (availability.state == AvailabilityState.FULL_REPORTED) continue

            val straightDistM = LocationTracker.haversineMeters(userLocation, entrance.location).roundToInt()
            val roadDistM = routeDistancesByZoneId[zone.id]
            val effectiveDistM = roadDistM ?: straightDistM

            // 40% Route distance suitability
            val distScore = (100f - (effectiveDistM / 2000f) * 100f).coerceIn(5f, 100f)

            // 25% Availability freshness
            val freshnessScore = when (val mins = availability.freshnessMinutes) {
                null -> 0f
                else -> if (availability.isStale) 10f else (100f - (mins / 15f) * 85f).coerceIn(15f, 100f)
            }

            // 20% Availability confidence (never converts UNKNOWN to AVAILABLE)
            val availConfScore = when (availability.state) {
                AvailabilityState.AVAILABLE_REPORTED -> 95f
                AvailabilityState.UNCERTAIN -> 45f
                AvailabilityState.STALE -> 20f
                else -> 10f
            }

            // 10% Route / lane accessibility for selected vehicle
            val accessibilityScore = ((entrance.laneWidthMeters / 6.5) * 100.0).toFloat().coerceIn(35f, 100f)

            // 5% Source reliability
            val srcUpper = zone.dataSource.uppercase()
            val sourceReliability = when {
                "SHOPKEEPER" in srcUpper -> 95f
                "DRIVER" in srcUpper -> 80f
                "DEMO" in srcUpper -> 65f
                else -> 40f
            }

            val rankScore = (
                distScore * 0.40f +
                    freshnessScore * 0.25f +
                    availConfScore * 0.20f +
                    accessibilityScore * 0.10f +
                    sourceReliability * 0.05f
                ).coerceIn(0f, 100f)

            val availDesc = when (availability.state) {
                AvailabilityState.AVAILABLE_REPORTED -> "with ${availability.availableSpacesReported} recently reported open spaces (${availability.freshnessMinutes}m ago)"
                AvailabilityState.STALE -> "though last report is ${availability.freshnessMinutes}m old (STALE)"
                AvailabilityState.UNCERTAIN -> "though recent reports conflict — verify on arrival"
                else -> "though live occupancy is currently UNKNOWN"
            }
            val distDesc = if (roadDistM != null) "${roadDistM}m route" else "~${straightDistM}m straight-line"

            out.add(
                RecommendationResult(
                    zone = zone,
                    entrance = entrance,
                    legality = legality,
                    availability = availability,
                    distanceMeters = straightDistM,
                    routeDistanceMeters = roadDistM,
                    estimatedMinutes = if (roadDistM != null) max(1, (roadDistM / 320.0).roundToInt()) else null,
                    overallRankScore = rankScore,
                    rankingReason = "Recommended because this verified ${vehicle.labelEn} zone ($distDesc) passes all municipal checks $availDesc.",
                    routeWaypoints = listOf(userLocation, entrance.location, zone.location),
                    turnInstruction = "Proceed toward ${entrance.name}",
                    isStraightLineApprox = roadDistM == null,
                )
            )
        }

        return out.sortedByDescending { it.overallRankScore }
    }

    fun scanCandidatesByBearing(
        userLocation: GeoPoint,
        compassHeadingDeg: Float,
        vehicle: VehicleCategory,
        zones: List<ParkingZone>,
        entrancesById: Map<String, SideLaneEntrance>,
        recentReports: List<CommunityReport> = emptyList(),
        maxDistanceMeters: Int = 1200,
    ): List<ScannerBearingCandidate> {
        val now = System.currentTimeMillis()
        val list = mutableListOf<ScannerBearingCandidate>()
        for (zone in zones) {
            val ent = entrancesById[zone.entranceId] ?: continue
            val d = LocationTracker.haversineMeters(userLocation, ent.location).roundToInt()
            if (d > maxDistanceMeters) continue
            val bearing = LocationTracker.initialBearingDeg(userLocation, ent.location)
            val delta = CompassTracker.signedHeadingDifferenceDeg(compassHeadingDeg, bearing)
            val absDelta = kotlin.math.abs(delta)
            list.add(
                ScannerBearingCandidate(
                    zone = zone,
                    entrance = ent,
                    legality = rulesEngine.evaluate(zone, vehicle, now),
                    availability = availabilityEngine.evaluate(zone, recentReports, now),
                    bearingDeg = bearing,
                    headingDeltaDeg = delta,
                    inViewingCone = absDelta <= 40f,
                    distanceMeters = d,
                )
            )
        }
        return list.sortedWith(
            compareByDescending<ScannerBearingCandidate> { it.inViewingCone }
                .thenBy { kotlin.math.abs(it.headingDeltaDeg) }
                .thenBy { it.distanceMeters },
        )
    }
}
