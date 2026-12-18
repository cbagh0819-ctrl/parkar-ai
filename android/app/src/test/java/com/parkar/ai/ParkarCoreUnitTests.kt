package com.parkar.ai

import com.parkar.ai.ar.ARFallbackManager
import com.parkar.ai.ar.ARNavigationEngine
import com.parkar.ai.compass.CompassTracker
import com.parkar.ai.config.AIProviderConfig
import com.parkar.ai.data.repository.ParkarRepository
import com.parkar.ai.domain.availability.ParkingAvailabilityEngine
import com.parkar.ai.domain.model.ArAvailabilityStatus
import com.parkar.ai.domain.model.ArTrackingStatus
import com.parkar.ai.domain.model.AvailabilityState
import com.parkar.ai.domain.model.CompassCalibration
import com.parkar.ai.domain.model.CompassTelemetry
import com.parkar.ai.domain.model.GeoPoint
import com.parkar.ai.domain.model.LegalityStatus
import com.parkar.ai.domain.model.LocationTelemetry
import com.parkar.ai.domain.model.ParkingRule
import com.parkar.ai.domain.model.ParkingZone
import com.parkar.ai.domain.model.ReportKind
import com.parkar.ai.domain.model.RouteStepItem
import com.parkar.ai.domain.model.VehicleCategory
import com.parkar.ai.location.LocationTracker
import com.parkar.ai.navigation.NavigationPhase
import com.parkar.ai.navigation.RouteTrackingManager
import com.parkar.ai.parking.ParkingDiscoveryManager
import com.parkar.ai.parking.ParkingRecommendationEngine
import com.parkar.ai.parking.ParkingRulesEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParkarCoreUnitTests {

    private val rulesEngine = ParkingRulesEngine()
    private val availabilityEngine = ParkingAvailabilityEngine(staleThresholdMinutes = 15L, duplicateCooldownMinutes = 3L)
    private val recEngine = ParkingRecommendationEngine(rulesEngine, availabilityEngine)
    private val discoveryManager = ParkingDiscoveryManager(rulesEngine, availabilityEngine, recEngine)

    private fun sampleZone(
        id: String = "z1",
        verified: Boolean = true,
        noParking: Boolean = false,
        blocked: Boolean = false,
        startHour: Int = 6,
        endHour: Int = 22,
        allowed: Set<VehicleCategory> = setOf(VehicleCategory.CAR, VehicleCategory.TWO_WHEELER),
        expiresAtMs: Long? = null,
        lastReportMs: Long? = System.currentTimeMillis(),
        avail: Int = 4,
        source: String = "SHOPKEEPER",
    ): ParkingZone {
        val now = System.currentTimeMillis()
        return ParkingZone(
            id = id,
            entranceId = "ent_$id",
            cityId = "nagpur",
            corridor = "Sitabuldi",
            name = "Sample Side Bay $id",
            location = GeoPoint(21.1439, 79.0822),
            walkBackMinutes = 1,
            totalCapacity = 10,
            reportedOccupied = 10 - avail,
            reportedAvailable = avail,
            lastReportTimestampMs = lastReportMs,
            dataSource = source,
            compatibleVehicles = allowed,
            hasLightingAndCctv = true,
            feeLabel = "Free",
            rule = ParkingRule(
                zoneId = id,
                cityId = "nagpur",
                isLegallyVerifiedRecord = verified,
                allowedVehicles = allowed,
                permittedStartHour = startHour,
                permittedEndHour = endHour,
                isExplicitNoParking = noParking,
                isBlockedOrObstruction = blocked,
                restrictions = if (noParking) "No Parking Zone" else "Verified bay",
                ruleVerifiedAtMs = now,
                ruleExpiresAtMs = expiresAtMs,
                authoritySource = if (verified) "DEMO_NMC_FIXTURE" else "UNVERIFIED",
                isDemoFixture = true,
            ),
            isDemoFixture = true,
        )
    }

    @Test
    fun haversine_and_bearing_are_accurate() {
        val a = GeoPoint(21.1424, 79.0796)
        val b = GeoPoint(21.1439, 79.0822)
        val dist = LocationTracker.haversineMeters(a, b)
        assertTrue("Expected distance ~317m, got $dist", dist in 280.0..360.0)

        val eastBearing = LocationTracker.initialBearingDeg(GeoPoint(21.14, 79.08), GeoPoint(21.14, 79.09))
        assertEquals(90f, eastBearing, 1.5f)
    }

    @Test
    fun compass_wraparound_smoothing_and_heading_difference() {
        assertEquals(350f, CompassTracker.normalizeHeadingDeg(-10f), 0.01f)
        assertEquals(10f, CompassTracker.normalizeHeadingDeg(370f), 0.01f)

        val smoothed = CompassTracker.smoothHeading(355f, 5f, alpha = 0.5f)
        assertTrue("Expected heading near 0/360 across North, got $smoothed", smoothed >= 355f || smoothed <= 5f)
        assertEquals(20f, CompassTracker.signedHeadingDifferenceDeg(350f, 10f), 0.01f)
        assertEquals(-20f, CompassTracker.signedHeadingDifferenceDeg(10f, 350f), 0.01f)
    }

    @Test
    fun parking_rules_engine_covers_all_statuses_and_vehicle_compatibility() {
        val now = 1_750_000_000_000L

        assertEquals(LegalityStatus.LEGAL_VERIFIED, rulesEngine.evaluate(sampleZone(), VehicleCategory.CAR, nowMs = now, hourOfDay24 = 12).status)
        assertEquals(LegalityStatus.UNVERIFIED, rulesEngine.evaluate(sampleZone(verified = false), VehicleCategory.CAR, nowMs = now, hourOfDay24 = 12).status)
        assertEquals(LegalityStatus.UNVERIFIED, rulesEngine.evaluate(sampleZone(expiresAtMs = now - 1000L), VehicleCategory.CAR, nowMs = now, hourOfDay24 = 12).status)
        assertEquals(LegalityStatus.ILLEGAL, rulesEngine.evaluate(sampleZone(noParking = true), VehicleCategory.CAR, nowMs = now, hourOfDay24 = 12).status)
        assertEquals(LegalityStatus.BLOCKED, rulesEngine.evaluate(sampleZone(blocked = true), VehicleCategory.CAR, nowMs = now, hourOfDay24 = 12).status)
        assertEquals(LegalityStatus.VEHICLE_INCOMPATIBLE, rulesEngine.evaluate(sampleZone(allowed = setOf(VehicleCategory.TWO_WHEELER)), VehicleCategory.CAR, nowMs = now, hourOfDay24 = 12).status)
        assertEquals(LegalityStatus.RESTRICTED_TIME, rulesEngine.evaluate(sampleZone(startHour = 8, endHour = 20), VehicleCategory.CAR, nowMs = now, hourOfDay24 = 23).status)
    }

    @Test
    fun availability_engine_marks_15m_stale_conflicts_uncertain_and_throttles_duplicates() {
        val now = 1_750_000_000_000L
        val freshZone = sampleZone(lastReportMs = now - 5 * 60_000L, avail = 5)
        assertEquals(AvailabilityState.AVAILABLE_REPORTED, availabilityEngine.evaluate(freshZone, emptyList(), now).state)

        // Unknown stays UNKNOWN (never converted to available)
        val unknownZone = sampleZone(lastReportMs = null, avail = 0)
        assertEquals(AvailabilityState.UNKNOWN, availabilityEngine.evaluate(unknownZone, emptyList(), now).state)

        val staleZone = sampleZone(lastReportMs = now - 20 * 60_000L, avail = 5)
        val staleEval = availabilityEngine.evaluate(staleZone, emptyList(), now)
        assertEquals(AvailabilityState.STALE, staleEval.state)
        assertTrue(staleEval.isStale)
        assertNull(staleEval.availableSpacesReported)

        val (rep1, ok1) = availabilityEngine.buildReport("drv_1", "DRIVER", freshZone, ReportKind.FREE_SPACES, VehicleCategory.CAR, 3, "3 open", false, nowMs = now)
        assertTrue(ok1)

        val (_, ok2) = availabilityEngine.buildReport("drv_1", "DRIVER", freshZone, ReportKind.FREE_SPACES, VehicleCategory.CAR, 2, "dup", false, nowMs = now + 30_000L)
        assertFalse(ok2)

        val (repOcc, _) = availabilityEngine.buildReport("drv_2", "DRIVER", freshZone, ReportKind.OCCUPIED, VehicleCategory.CAR, 0, "Full", false, nowMs = now + 60_000L)
        val conflictEval = availabilityEngine.evaluate(freshZone, listOf(rep1, repOcc), now + 90_000L)
        assertEquals(AvailabilityState.UNCERTAIN, conflictEval.state)
    }

    @Test
    fun automatic_discovery_and_section8_ranking_are_deterministic() {
        val repo = ParkarRepository(context = null)
        val entrances = repo.getEntrances().associateBy { it.id }

        val sitabuldiLoc = GeoPoint(21.1424, 79.0796)
        val outcomeCar = discoveryManager.discover(
            userLocation = sitabuldiLoc,
            vehicle = VehicleCategory.CAR,
            zones = repo.getAllZones(),
            entrancesById = entrances,
            recentReports = emptyList(),
            maxRadiusMeters = 2000,
        )
        assertTrue(outcomeCar.bestRecommendation != null)
        assertEquals(LegalityStatus.LEGAL_VERIFIED, outcomeCar.bestRecommendation!!.legality.status)
        assertTrue(outcomeCar.unverifiedAlternatives.any { it.id == "pkt_unverified_alley" })

        // Far-away location with no nearby parking returns explicit non-match message
        val farLoc = GeoPoint(19.0760, 72.8777)
        val emptyOutcome = discoveryManager.discover(farLoc, VehicleCategory.CAR, repo.getAllZones(), entrances)
        assertNull(emptyOutcome.bestRecommendation)
        assertEquals("No verified parking found nearby.", emptyOutcome.statusMessage)
    }

    @Test
    fun live_route_polyline_progress_off_route_rerouting_and_arrival() {
        val tracker = RouteTrackingManager(offRouteThresholdMeters = 45.0, arrivalRadiusMeters = 25.0, consecutiveOffRouteRequired = 2)
        // L-shaped polyline: South -> North (111m) -> East (111m) = ~222m total route
        val polyline = listOf(
            GeoPoint(21.1400, 79.0800),
            GeoPoint(21.1410, 79.0800),
            GeoPoint(21.1410, 79.0810),
        )
        val steps = listOf(RouteStepItem("Turn right onto Side Lane", "TURN_RIGHT", 110))

        // On route halfway along first leg: remaining polyline dist ~160m (more than straight line!)
        val onRoutePt = GeoPoint(21.1405, 79.0800)
        val (phaseOn, progOn, rerouteOn) = tracker.evaluateProgress(onRoutePt, 8f, 5f, polyline, steps, false, nowMs = 1000L)
        assertTrue(phaseOn == NavigationPhase.ON_ROUTE || phaseOn == NavigationPhase.APPROACHING_TURN)
        assertFalse(rerouteOn)
        assertTrue("Expected polyline remaining ~160m, got ${progOn.remainingMetersAlongPolyline}", progOn.remainingMetersAlongPolyline in 140..185)

        // Two consecutive off-route deviations (> 45m) trigger reroute cleanly
        val offRoutePt = GeoPoint(21.1405, 79.0807)
        val (p1, _, r1) = tracker.evaluateProgress(offRoutePt, 10f, 5f, polyline, steps, false, nowMs = 20_000L)
        assertEquals(NavigationPhase.OFF_ROUTE_REROUTING, p1)
        assertFalse(r1) // single sample doesn't spam reroute yet
        val (p2, _, r2) = tracker.evaluateProgress(offRoutePt, 10f, 5f, polyline, steps, false, nowMs = 23_000L)
        assertEquals(NavigationPhase.OFF_ROUTE_REROUTING, p2)
        assertTrue(r2)

        // Reaching destination within geofence & good GPS triggers ARRIVED
        val arrivedPt = GeoPoint(21.1410, 79.08095)
        val (pArr, _, _) = tracker.evaluateProgress(arrivedPt, 8f, 1f, polyline, steps, false, nowMs = 30_000L)
        assertEquals(NavigationPhase.ARRIVED, pArr)
    }

    @Test
    fun ar_fallback_and_secrets_never_hardcoded() {
        val fb = ARFallbackManager()
        val missingLoc = LocationTelemetry(null, null, null, null, 0f, false, false, false, updatedAtMs = 0L)
        val compass = CompassTelemetry(90f, 0f, 0f, CompassCalibration.HIGH, true, 1L)
        val arPaused = ArTrackingStatus(ArAvailabilityStatus.SUPPORTED_INSTALLED, false, "PAUSED", false, false, "")
        assertTrue(fb.evaluate(arPaused, missingLoc, compass).shouldUseMapFallback)

        val navEngine = ARNavigationEngine()
        val guidance = navEngine.computeGuidance(GeoPoint(21.14, 79.08), 85f, GeoPoint(21.14, 79.09))
        assertTrue(guidance.distanceMeters > 900)
        assertEquals("Continue Straight", guidance.turnGuidance)

        // Default unconfigured build must have empty Maps key unless locally injected in secrets.properties
        assertFalse(AIProviderConfig.hasAndroidMapsKey())
    }
}
