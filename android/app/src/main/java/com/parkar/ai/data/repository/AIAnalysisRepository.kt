package com.parkar.ai.data.repository

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.parkar.ai.config.AIConfiguration
import com.parkar.ai.config.AIProviderConfig
import com.parkar.ai.data.remote.ParkarApiService
import com.parkar.ai.domain.model.AIObservationScene
import com.parkar.ai.domain.model.AISignAnalysis
import com.parkar.ai.domain.model.AvailabilityPrediction
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.max
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Android Hybrid AI Repository (`AIAnalysisRepository.kt`).
 * Compresses images locally before upload, communicates exclusively with backend AI proxy endpoints,
 * handles timeouts / missing credentials cleanly without affecting map navigation.
 */
class AIAnalysisRepository {

    private val aiClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(AIProviderConfig.REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    private fun api(baseUrl: String): ParkarApiService = ParkarApiService.create(baseUrl, aiClient)

    suspend fun fetchCapabilities(baseUrl: String, verifyAuth: Boolean = false): AIConfiguration? {
        return try {
            val resp = api(baseUrl).getConfiguration(verifyAuth)
            val body = resp.body() ?: return null
            AIConfiguration(
                backendAiConfigured = body.ai.configured,
                aiProvider = body.ai.provider,
                modelVersion = body.ai.model_version,
                aiAuthValid = body.ai.auth_valid,
                statusDetail = body.ai.status_detail,
                googleRoutesConfigured = body.routing.google_routes_configured,
                osrmConfigured = body.routing.osrm_configured,
                androidMapsKeyConfigured = AIProviderConfig.hasAndroidMapsKey(),
            )
        } catch (_: Exception) {
            null
        }
    }

    fun compressJpegFile(photoFile: File): ByteArray? {
        return try {
            val bmp = BitmapFactory.decodeFile(photoFile.absolutePath) ?: return photoFile.readBytes()
            val maxEdge = max(bmp.width, bmp.height)
            val scaled = if (maxEdge > AIProviderConfig.IMAGE_UPLOAD_MAX_DIMENSION_PX) {
                val ratio = AIProviderConfig.IMAGE_UPLOAD_MAX_DIMENSION_PX.toFloat() / maxEdge.toFloat()
                Bitmap.createScaledBitmap(
                    bmp,
                    max(1, (bmp.width * ratio).toInt()),
                    max(1, (bmp.height * ratio).toInt()),
                    true,
                )
            } else {
                bmp
            }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, AIProviderConfig.IMAGE_UPLOAD_JPEG_QUALITY, out)
            if (scaled !== bmp) scaled.recycle()
            bmp.recycle()
            out.toByteArray()
        } catch (_: Exception) {
            runCatching { photoFile.readBytes() }.getOrNull()
        }
    }

    suspend fun analyzeScene(
        baseUrl: String,
        bearerToken: String?,
        photoFile: File,
        zoneId: String?,
        consentGiven: Boolean,
    ): Pair<AIObservationScene?, String> {
        val bytes = compressJpegFile(photoFile) ?: return null to "Unable to read captured image."
        return try {
            val part = MultipartBody.Part.createFormData(
                "image",
                photoFile.name,
                bytes.toRequestBody("image/jpeg".toMediaType()),
            )
            val zonePart = zoneId?.toRequestBody("text/plain".toMediaType())
            val consentPart = consentGiven.toString().toRequestBody("text/plain".toMediaType())
            val resp = api(baseUrl).analyzeVisionScene(bearerToken, part, zonePart, consentPart)
            if (resp.isSuccessful && resp.body() != null) {
                val b = resp.body()!!
                AIObservationScene(
                    observationId = b.observation_id,
                    aiConfigured = b.ai_configured,
                    provider = b.provider,
                    modelVersion = b.model_version,
                    vehicleCount = b.vehicle_count,
                    possibleEmptyAreas = b.possible_empty_areas,
                    sideLaneCandidate = b.side_lane_candidate,
                    roadSurfaceVisible = b.road_surface_visible,
                    visibleRestrictionSign = b.visible_restriction_sign,
                    obstructions = b.obstructions,
                    roadMarkings = b.road_markings,
                    confidence = b.confidence,
                    analysisStatus = b.analysis_status,
                    summary = b.summary,
                    legalNotice = b.legal_notice,
                    photoStored = b.photo_stored,
                ) to "AI observation received (${b.analysis_status})."
            } else {
                null to "Vision service error (${resp.code()})."
            }
        } catch (e: Exception) {
            null to "AI vision unavailable offline (${e.message ?: "connection error"})."
        }
    }

    suspend fun analyzeSign(
        baseUrl: String,
        bearerToken: String?,
        photoFile: File,
        zoneId: String?,
        consentGiven: Boolean,
    ): Pair<AISignAnalysis?, String> {
        val bytes = compressJpegFile(photoFile) ?: return null to "Unable to read sign photo."
        return try {
            val part = MultipartBody.Part.createFormData(
                "image",
                photoFile.name,
                bytes.toRequestBody("image/jpeg".toMediaType()),
            )
            val zonePart = zoneId?.toRequestBody("text/plain".toMediaType())
            val consentPart = consentGiven.toString().toRequestBody("text/plain".toMediaType())
            val resp = api(baseUrl).analyzeParkingSign(bearerToken, part, zonePart, consentPart)
            if (resp.isSuccessful && resp.body() != null) {
                val b = resp.body()!!
                AISignAnalysis(
                    observationId = b.observation_id,
                    aiConfigured = b.ai_configured,
                    provider = b.provider,
                    modelVersion = b.model_version,
                    detectedCategory = b.detected_category,
                    extractedText = b.extracted_text,
                    confidence = b.confidence,
                    possibleRestriction = b.possible_restriction,
                    suggestedVerificationState = b.suggested_verification_state,
                    legalNotice = b.legal_notice,
                    photoStored = b.photo_stored,
                ) to "Sign analysis completed (${b.detected_category})."
            } else {
                null to "Sign analysis error (${resp.code()})."
            }
        } catch (e: Exception) {
            null to "Sign analysis unavailable offline (${e.message ?: "connection error"})."
        }
    }

    suspend fun deleteObservation(baseUrl: String, bearerToken: String?, observationId: String): Boolean {
        return try {
            api(baseUrl).deleteObservation(bearerToken, observationId).isSuccessful
        } catch (_: Exception) {
            false
        }
    }

    suspend fun fetchPrediction(baseUrl: String, zoneId: String, arrivalMinutes: Int = 10): AvailabilityPrediction? {
        return try {
            val resp = api(baseUrl).getPrediction(zoneId, arrivalMinutes)
            val b = resp.body() ?: return null
            AvailabilityPrediction(
                zoneId = b.zone_id,
                zoneName = b.zone_name,
                status = b.status,
                label = b.label,
                expectedArrivalTimeIso = b.expected_arrival_time,
                expectedOccupancyPct = b.expected_occupancy_pct,
                estimatedAvailable = b.estimated_available,
                totalCapacity = b.total_capacity,
                confidence = b.confidence,
                trainingDataCoverage = b.training_data_coverage,
                modelVersion = b.model_version,
            )
        } catch (_: Exception) {
            null
        }
    }
}
