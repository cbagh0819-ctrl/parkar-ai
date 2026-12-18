package com.parkar.ai.parking

import com.parkar.ai.domain.model.LegalityEvaluation
import com.parkar.ai.domain.model.LegalityStatus
import com.parkar.ai.domain.model.ParkingZone
import com.parkar.ai.domain.model.VehicleCategory
import java.util.Calendar

/**
 * Deterministic Parking Rules Engine (`ParkingRulesEngine.kt`) — NO AI / NO ML.
 * Legal status relies strictly on authorized database rule records.
 */
class ParkingRulesEngine {

    fun evaluate(
        zone: ParkingZone,
        vehicle: VehicleCategory,
        nowMs: Long = System.currentTimeMillis(),
        hourOfDay24: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
    ): LegalityEvaluation {
        val rule = zone.rule

        if (!rule.isLegallyVerifiedRecord) {
            return LegalityEvaluation(
                status = LegalityStatus.UNVERIFIED,
                explanation = "No verified municipal parking rule on file — check on-site signs.",
                authoritySource = rule.authoritySource,
                isDemoFixture = rule.isDemoFixture,
            )
        }

        val expMs = rule.ruleExpiresAtMs
        if (expMs != null && expMs < nowMs) {
            return LegalityEvaluation(
                status = LegalityStatus.UNVERIFIED,
                explanation = "Verified parking rule expired — municipal re-verification needed.",
                authoritySource = rule.authoritySource,
                isDemoFixture = rule.isDemoFixture,
            )
        }

        if (rule.isExplicitNoParking) {
            return LegalityEvaluation(
                status = LegalityStatus.ILLEGAL,
                explanation = "Explicit No-Parking / traffic restriction applies (${rule.restrictions}).",
                authoritySource = rule.authoritySource,
                isDemoFixture = rule.isDemoFixture,
            )
        }

        if (rule.isBlockedOrObstruction) {
            return LegalityEvaluation(
                status = LegalityStatus.BLOCKED,
                explanation = "Entrance or parking bay marked blocked / obstructed.",
                authoritySource = rule.authoritySource,
                isDemoFixture = rule.isDemoFixture,
            )
        }

        if (vehicle !in rule.allowedVehicles) {
            return LegalityEvaluation(
                status = LegalityStatus.VEHICLE_INCOMPATIBLE,
                explanation = "Permitted strictly for ${rule.allowedVehicles.joinToString { it.labelEn }}; incompatible with ${vehicle.labelEn}.",
                authoritySource = rule.authoritySource,
                isDemoFixture = rule.isDemoFixture,
            )
        }

        val s = rule.permittedStartHour
        val e = rule.permittedEndHour
        val allowedNow = if (s <= e) (hourOfDay24 in s until e) else (hourOfDay24 >= s || hourOfDay24 < e)
        if (!allowedNow) {
            return LegalityEvaluation(
                status = LegalityStatus.RESTRICTED_TIME,
                explanation = "Parking restricted outside ${"%02d".format(s)}:00–${"%02d".format(e)}:00.",
                authoritySource = rule.authoritySource,
                isDemoFixture = rule.isDemoFixture,
            )
        }

        val tag = if (rule.isDemoFixture) " [DEMO FIXTURE]" else ""
        return LegalityEvaluation(
            status = LegalityStatus.LEGAL_VERIFIED,
            explanation = "Legally verified for ${vehicle.labelEn} (${"%02d".format(s)}:00–${"%02d".format(e)}:00)$tag.",
            authoritySource = rule.authoritySource,
            isDemoFixture = rule.isDemoFixture,
        )
    }
}
