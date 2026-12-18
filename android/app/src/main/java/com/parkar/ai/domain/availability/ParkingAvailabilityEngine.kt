package com.parkar.ai.domain.availability

import com.parkar.ai.domain.model.AvailabilityEvaluation
import com.parkar.ai.domain.model.AvailabilityState
import com.parkar.ai.domain.model.CommunityReport
import com.parkar.ai.domain.model.ParkingZone
import com.parkar.ai.domain.model.ReportKind
import com.parkar.ai.domain.model.VehicleCategory
import kotlin.math.max

/**
 * Deterministic Live Availability & Report Freshness Engine — NO AI / NO ML.
 * - Reports older than `staleThresholdMinutes` (default 15m) automatically become STALE.
 * - Conflicting recent reports return UNCERTAIN.
 * - Duplicate submissions within cooldown are throttled.
 */
class ParkingAvailabilityEngine(
    private val staleThresholdMinutes: Long = 15L,
    private val duplicateCooldownMinutes: Long = 3L,
) {
    private val recentByUserZone = mutableMapOf<String, Long>()

    fun evaluate(
        zone: ParkingZone,
        recentReports: List<CommunityReport> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
    ): AvailabilityEvaluation {
        val obsTs = zone.lastReportTimestampMs?.takeIf { it > 0L }
        if (obsTs == null) {
            return AvailabilityEvaluation(
                state = AvailabilityState.UNKNOWN,
                freshnessMinutes = null,
                availableSpacesReported = null,
                isStale = false,
                isConflicted = false,
                evidenceLabel = "No recent user or shopkeeper report",
            )
        }

        val ageMins = max(0L, (nowMs - obsTs) / 60_000L)
        if (ageMins > staleThresholdMinutes) {
            return AvailabilityEvaluation(
                state = AvailabilityState.STALE,
                freshnessMinutes = ageMins,
                availableSpacesReported = null,
                isStale = true,
                isConflicted = false,
                evidenceLabel = "Last report ${ageMins}m ago (STALE > ${staleThresholdMinutes}m)",
            )
        }

        // Check conflicting reports in last 10 mins
        val recentKinds = recentReports
            .filter { it.zoneId == zone.id && !it.isDuplicateFlagged && (nowMs - it.timestampMs) <= 10 * 60_000L }
            .map { it.reportKind }
            .toSet()
        if (ReportKind.FREE_SPACES in recentKinds && (ReportKind.OCCUPIED in recentKinds || ReportKind.BLOCKED_ENTRANCE in recentKinds)) {
            return AvailabilityEvaluation(
                state = AvailabilityState.UNCERTAIN,
                freshnessMinutes = ageMins,
                availableSpacesReported = zone.reportedAvailable,
                isStale = false,
                isConflicted = true,
                evidenceLabel = "Conflicting reports (${ageMins}m ago) — verify on arrival",
            )
        }

        return when {
            zone.reportedAvailable <= 0 -> AvailabilityEvaluation(
                state = AvailabilityState.FULL_REPORTED,
                freshnessMinutes = ageMins,
                availableSpacesReported = 0,
                isStale = false,
                isConflicted = false,
                evidenceLabel = "${zone.dataSource} • Full (${ageMins}m ago)",
            )
            else -> AvailabilityEvaluation(
                state = AvailabilityState.AVAILABLE_REPORTED,
                freshnessMinutes = ageMins,
                availableSpacesReported = zone.reportedAvailable,
                isStale = false,
                isConflicted = false,
                evidenceLabel = "${zone.dataSource} • ${zone.reportedAvailable} open (${ageMins}m ago)",
            )
        }
    }

    fun validateSubmission(
        reporterId: String,
        zoneId: String,
        spaces: Int?,
        zoneCapacity: Int?,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<Boolean, String> {
        if (spaces != null) {
            if (spaces < 0) return false to "Spaces cannot be negative."
            if (zoneCapacity != null && spaces > zoneCapacity) {
                return false to "Reported spaces ($spaces) exceed bay capacity ($zoneCapacity)."
            }
        }
        val key = "$reporterId:$zoneId"
        val prev = recentByUserZone[key]
        if (prev != null && (nowMs - prev) < duplicateCooldownMinutes * 60_000L) {
            return false to "Duplicate update throttled within $duplicateCooldownMinutes min cooldown."
        }
        return true to "Accepted"
    }

    fun buildReport(
        reporterId: String,
        reporterType: String,
        zone: ParkingZone,
        reportKind: ReportKind,
        vehicleCategory: VehicleCategory,
        availableSpaces: Int?,
        note: String,
        hasPhotoEvidence: Boolean,
        photoLocalPath: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<CommunityReport, Boolean> {
        val (valid, _) = validateSubmission(reporterId, zone.id, availableSpaces, zone.totalCapacity, nowMs)
        if (valid) {
            recentByUserZone["$reporterId:${zone.id}"] = nowMs
        }
        val report = CommunityReport(
            id = "rep_${nowMs}_${(100..999).random()}",
            zoneId = zone.id,
            zoneName = zone.name,
            reporterType = reporterType,
            reportKind = reportKind,
            vehicleCategory = vehicleCategory,
            availableSpaces = availableSpaces,
            note = note,
            hasPhotoEvidence = hasPhotoEvidence,
            photoLocalPath = photoLocalPath,
            timestampMs = nowMs,
            isDuplicateFlagged = !valid,
        )
        return report to valid
    }
}
