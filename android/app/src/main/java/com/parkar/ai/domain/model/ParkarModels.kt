package com.parkar.ai.domain.model

enum class VehicleCategory(
    val labelEn: String,
    val shortChipEn: String,
    val labelHi: String,
    val labelMr: String,
    val descEn: String,
    val minLaneWidthMeters: Double,
) {
    CAR("Car", "Car", "कार", "कार", "Standard 4-wheeler bay (4.8m lane)", 4.8),
    TWO_WHEELER("Bike", "Bike", "बाइक", "दुचाकी", "Motorcycle & scooter (2.2m lane)", 2.2),
    BICYCLE("Cycle", "Cycle", "साइकिल", "सायकल", "Compact cycle curb (1.2m fit)", 1.2),
}

enum class AppLanguage(val code: String, val displayName: String) {
    EN("EN", "English"),
    HI("HI", "हिंदी"),
    MR("MR", "मराठी"),
}

enum class LegalityStatus {
    LEGAL_VERIFIED,
    ILLEGAL,
    RESTRICTED_TIME,
    VEHICLE_INCOMPATIBLE,
    BLOCKED,
    UNVERIFIED,
}

enum class AvailabilityState {
    AVAILABLE_REPORTED,
    OCCUPIED_REPORTED,
    FULL_REPORTED,
    UNKNOWN,
    STALE,
    UNCERTAIN,
}

enum class ReportKind(val labelEn: String) {
    FREE_SPACES("Report Free Spaces"),
    OCCUPIED("Report Occupied"),
    INCORRECT_DATA("Report Incorrect Info"),
    BLOCKED_ENTRANCE("Report Blocked Entrance"),
}

enum class CameraOwner {
    NONE,
    ARCORE,
    CAMERAX,
}

enum class ArAvailabilityStatus {
    CHECKING,
    SUPPORTED_INSTALLED,
    SUPPORTED_NEEDS_INSTALL,
    UNSUPPORTED_DEVICE,
}

enum class CompassCalibration {
    HIGH,
    MEDIUM,
    LOW_NEEDS_FIGURE_8,
    UNAVAILABLE,
}

data class GeoPoint(
    val lat: Double,
    val lng: Double,
)

data class LocationTelemetry(
    val lat: Double?,
    val lng: Double?,
    val altitudeMeters: Double?,
    val accuracyMeters: Float?,
    val speedMetersPerSec: Float,
    val hasFinePermission: Boolean,
    val hasCoarsePermission: Boolean,
    val hasLiveFix: Boolean,
    val isManualLocation: Boolean = false,
    val updatedAtMs: Long,
) {
    val isMovingSignificantly: Boolean
        get() = speedMetersPerSec > 2.2f

    val isAccuracyGoodForNav: Boolean
        get() = accuracyMeters == null || accuracyMeters <= 35f
}

data class CompassTelemetry(
    val azimuthDeg: Float,
    val pitchDeg: Float,
    val rollDeg: Float,
    val calibration: CompassCalibration,
    val sensorAvailable: Boolean,
    val updatedAtMs: Long,
)

data class ArTrackingStatus(
    val availability: ArAvailabilityStatus,
    val isSessionRunning: Boolean,
    val trackingConfidenceLabel: String,
    val isTrackingGood: Boolean,
    val anchorPlaced: Boolean,
    val statusDetail: String,
)

data class RoadSegment(
    val id: String,
    val name: String,
    val isMainRoad: Boolean,
    val points: List<GeoPoint>,
)

data class SideLaneEntrance(
    val id: String,
    val cityId: String,
    val corridor: String,
    val name: String,
    val location: GeoPoint,
    val entranceHeadingDeg: Float,
    val laneWidthMeters: Double,
    val description: String,
    val isDemoData: Boolean = true,
)

data class ParkingRule(
    val zoneId: String,
    val cityId: String,
    val isLegallyVerifiedRecord: Boolean,
    val allowedVehicles: Set<VehicleCategory>,
    val permittedStartHour: Int,
    val permittedEndHour: Int,
    val isExplicitNoParking: Boolean,
    val isBlockedOrObstruction: Boolean,
    val restrictions: String,
    val ruleVerifiedAtMs: Long?,
    val ruleExpiresAtMs: Long?,
    val authoritySource: String,
    val isDemoFixture: Boolean = true,
)

data class ParkingZone(
    val id: String,
    val entranceId: String,
    val cityId: String,
    val corridor: String,
    val name: String,
    val location: GeoPoint,
    val walkBackMinutes: Int,
    val totalCapacity: Int?,
    val reportedOccupied: Int,
    val reportedAvailable: Int,
    val lastReportTimestampMs: Long?,
    val dataSource: String,
    val compatibleVehicles: Set<VehicleCategory>,
    val hasLightingAndCctv: Boolean,
    val feeLabel: String,
    val rule: ParkingRule,
    val isDemoFixture: Boolean = true,
)

data class LegalityEvaluation(
    val status: LegalityStatus,
    val explanation: String,
    val authoritySource: String,
    val isDemoFixture: Boolean,
)

data class AvailabilityEvaluation(
    val state: AvailabilityState,
    val freshnessMinutes: Long?,
    val availableSpacesReported: Int?,
    val isStale: Boolean,
    val isConflicted: Boolean,
    val evidenceLabel: String,
)

data class ScannerBearingCandidate(
    val zone: ParkingZone,
    val entrance: SideLaneEntrance,
    val legality: LegalityEvaluation,
    val availability: AvailabilityEvaluation,
    val bearingDeg: Float,
    val headingDeltaDeg: Float,
    val inViewingCone: Boolean,
    val distanceMeters: Int,
)

data class RecommendationResult(
    val zone: ParkingZone,
    val entrance: SideLaneEntrance,
    val legality: LegalityEvaluation,
    val availability: AvailabilityEvaluation,
    val distanceMeters: Int,
    val routeDistanceMeters: Int? = null,
    val estimatedMinutes: Int? = null,
    val overallRankScore: Float,
    val rankingReason: String,
    val routeWaypoints: List<GeoPoint>,
    val turnInstruction: String,
    val isStraightLineApprox: Boolean = true,
)

data class DiscoveryOutcome(
    val searchedRadiusMeters: Int,
    val bestRecommendation: RecommendationResult?,
    val alternatives: List<RecommendationResult>,
    val unverifiedAlternatives: List<ParkingZone>,
    val statusMessage: String,
)

data class RouteStepItem(
    val instruction: String,
    val maneuver: String,
    val distanceMeters: Int,
)

data class LiveRouteOutput(
    val waypoints: List<GeoPoint>,
    val distanceMeters: Int,
    val durationSeconds: Int?,
    val estimatedMinutes: Int?,
    val turnInstruction: String,
    val steps: List<RouteStepItem> = emptyList(),
    val routingAvailable: Boolean,
    val isStraightLineApprox: Boolean = !routingAvailable,
    val sourceLabel: String = "OFFLINE_APPROX",
    val modeNotice: String? = null,
)

data class AIObservationScene(
    val observationId: String,
    val aiConfigured: Boolean,
    val provider: String,
    val modelVersion: String,
    val vehicleCount: Int?,
    val possibleEmptyAreas: Int?,
    val sideLaneCandidate: Boolean,
    val roadSurfaceVisible: Boolean,
    val visibleRestrictionSign: Boolean,
    val obstructions: List<String>,
    val roadMarkings: String,
    val confidence: Double,
    val analysisStatus: String,
    val summary: String,
    val legalNotice: String,
    val photoStored: Boolean,
)

data class AISignAnalysis(
    val observationId: String,
    val aiConfigured: Boolean,
    val provider: String,
    val modelVersion: String,
    val detectedCategory: String,
    val extractedText: String,
    val confidence: Double,
    val possibleRestriction: String,
    val suggestedVerificationState: String,
    val legalNotice: String,
    val photoStored: Boolean,
)

data class AvailabilityPrediction(
    val zoneId: String,
    val zoneName: String,
    val status: String,
    val label: String,
    val expectedArrivalTimeIso: String,
    val expectedOccupancyPct: Double,
    val estimatedAvailable: Int,
    val totalCapacity: Int?,
    val confidence: Double,
    val trainingDataCoverage: Int,
    val modelVersion: String,
)

data class CommunityReport(
    val id: String,
    val zoneId: String,
    val zoneName: String,
    val reporterType: String,
    val reportKind: ReportKind,
    val vehicleCategory: VehicleCategory,
    val availableSpaces: Int?,
    val note: String,
    val hasPhotoEvidence: Boolean,
    val photoLocalPath: String? = null,
    val confirmations: Int = 0,
    val timestampMs: Long,
    val isDuplicateFlagged: Boolean = false,
)

data class ParkingSessionItem(
    val id: String,
    val zoneId: String,
    val zoneName: String,
    val corridor: String,
    val vehicleCategory: VehicleCategory,
    val entryTimeMs: Long,
    val exitTimeMs: Long? = null,
    val durationMinutes: Int = 0,
    val legalityStatus: LegalityStatus,
    val status: String = "COMPLETED",
)

data class UserProfile(
    val id: String = "local_driver",
    val name: String = "Driver User",
    val email: String = "driver@parkar.local",
    val role: String = "DRIVER",
    val isAuthenticated: Boolean = false,
)

data class ImpactStats(
    val totalZonesMapped: Int,
    val verifiedZonesCount: Int,
    val openSpacesReported: Int,
    val communityReportsCount: Int,
    val parkingSessionsCount: Int,
    val activeDiversionConfirmed: Int,
    val avgSearchMinutes: Double?,
    val isDemoMode: Boolean,
)
