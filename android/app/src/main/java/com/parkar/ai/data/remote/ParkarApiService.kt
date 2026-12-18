package com.parkar.ai.data.remote

import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

data class HealthDto(
    val status: String,
    val ai_enabled: Boolean,
    val ai_configured: Boolean = false,
    val ai_provider: String = "gemini",
    val ai_model: String = "gemini-3.5-flash-lite",
    val google_routes_configured: Boolean = false,
    val osrm_configured: Boolean = false,
    val total_zones: Int,
    val live_zones: Int,
    val total_reports: Int,
)

data class AiCapabilitiesDto(
    val configured: Boolean,
    val provider: String,
    val model_version: String,
    val auth_valid: Boolean?,
    val status_detail: String,
    val checked_at: String,
)

data class RoutingCapabilitiesDto(
    val google_routes_configured: Boolean,
    val osrm_configured: Boolean,
    val travel_modes: List<String>,
)

data class ConfigRespDto(
    val ai: AiCapabilitiesDto,
    val routing: RoutingCapabilitiesDto,
)

data class LoginReqDto(val email: String, val password: String)
data class RegisterReqDto(
    val name: String,
    val email: String,
    val password: String,
    val role: String = "DRIVER",
    val preferred_vehicle: String = "CAR",
    val preferred_language: String = "EN",
)
data class UserDto(
    val id: String,
    val name: String,
    val email: String,
    val role: String,
    val preferred_vehicle: String,
    val preferred_language: String,
    val city_id: String,
)
data class TokenDto(val access_token: String, val token_type: String, val user: UserDto)
data class ProfileUpdateReqDto(val name: String?, val preferred_vehicle: String?, val preferred_language: String?)

data class ParkingZoneDto(
    val id: String,
    val entrance_id: String,
    val city_id: String,
    val corridor: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    val entrance_lat: Double,
    val entrance_lng: Double,
    val entrance_heading_deg: Float,
    val walk_back_minutes: Int,
    val total_capacity: Int?,
    val reported_occupied: Int,
    val reported_available: Int,
    val age_minutes: Long?,
    val data_source: String,
    val allowed_vehicles: List<String>,
    val legality_status: String,
    val legality_explanation: String,
    val availability_status: String,
    val restrictions: String,
    val permitted_hours: String,
    val authority_source: String,
    val fee_label: String,
    val has_lighting_cctv: Boolean,
    val is_demo_fixture: Boolean,
    val distance_meters: Int? = null,
    val route_distance_meters: Int? = null,
    val recommendation_score: Float? = null,
    val recommendation_reason: String? = null,
)

data class RouteStepDto(
    val instruction: String,
    val maneuver: String,
    val distance_meters: Int,
)

data class RouteComputeReqDto(
    val from_lat: Double,
    val from_lng: Double,
    val to_lat: Double? = null,
    val to_lng: Double? = null,
    val zone_id: String? = null,
    val vehicle_category: String = "CAR",
)

data class RouteRespDto(
    val source: String = "",
    val travel_mode: String = "DRIVE",
    val travel_mode_supported: Boolean = true,
    val mode_notice: String? = null,
    val distance_meters: Int = 0,
    val duration_seconds: Int? = null,
    val drive_eta_minutes: Int? = null,
    val turn_instruction: String = "",
    val steps: List<RouteStepDto> = emptyList(),
    val waypoints: List<List<Double>> = emptyList(),
    val routing_available: Boolean = false,
    val is_straight_line_approx: Boolean = true,
    val computed_at: String? = null,
)

data class RecommendationsRespDto(
    val vehicle: String,
    val searched_radius_m: Int,
    val verified_count: Int,
    val best_recommendation: ParkingZoneDto?,
    val best_route: RouteRespDto?,
    val alternatives: List<ParkingZoneDto>,
    val unverified_alternatives: List<ParkingZoneDto>,
    val message: String,
)

data class VisionAnalyzeRespDto(
    val observation_id: String,
    val ai_configured: Boolean,
    val provider: String,
    val model_version: String,
    val vehicle_count: Int?,
    val possible_empty_areas: Int?,
    val side_lane_candidate: Boolean,
    val road_surface_visible: Boolean,
    val visible_restriction_sign: Boolean,
    val obstructions: List<String> = emptyList(),
    val road_markings: String = "none",
    val confidence: Double,
    val analysis_status: String,
    val summary: String,
    val legal_notice: String,
    val photo_stored: Boolean = false,
)

data class SignAnalyzeRespDto(
    val observation_id: String,
    val ai_configured: Boolean,
    val provider: String,
    val model_version: String,
    val detected_category: String,
    val extracted_text: String,
    val confidence: Double,
    val possible_restriction: String,
    val suggested_verification_state: String,
    val legal_notice: String,
    val photo_stored: Boolean = false,
)

data class PredictionRespDto(
    val prediction_id: String,
    val zone_id: String,
    val zone_name: String,
    val status: String,
    val label: String,
    val prediction_timestamp: String,
    val expected_arrival_time: String,
    val expected_occupancy_pct: Double,
    val estimated_available: Int,
    val total_capacity: Int?,
    val confidence: Double,
    val training_data_coverage: Int,
    val model_version: String,
)

data class SideLaneCandidateDto(
    val zone_id: String,
    val entrance_id: String,
    val name: String,
    val zone_name: String,
    val corridor: String,
    val distance_meters: Int,
    val bearing_deg: Float,
    val heading_delta_deg: Float,
    val in_view_cone: Boolean,
    val discovery_status: String,
    val legality_status: String,
    val legality_explanation: String,
    val has_ai_scene_support: Boolean,
    val match_score: Double,
)

data class SideLanesRespDto(
    val count: Int,
    val candidates: List<SideLaneCandidateDto>,
)

data class ReportReqDto(
    val zone_id: String,
    val report_type: String,
    val vehicle_category: String,
    val reported_spaces: Int?,
    val note: String,
    val lat: Double? = null,
    val lng: Double? = null,
)
data class ReportRespDto(val accepted: Boolean, val message: String, val report_id: String?, val available_spaces: Int?)
data class ConfirmParkReqDto(val zone_id: String, val vehicle_category: String, val search_time_minutes: Double? = null)
data class ConfirmParkRespDto(val confirmed: Boolean, val session_id: String, val zone_id: String, val zone_name: String, val entry_time: String, val reported_available: Int)
data class LeaveParkReqDto(val session_id: String?, val zone_id: String?)
data class LeaveParkRespDto(val left: Boolean, val session_id: String, val zone_id: String, val duration_minutes: Int)
data class SessionDto(val id: String, val zone_id: String, val zone_name: String, val corridor: String, val vehicle_category: String, val entry_time: String, val exit_time: String?, val duration_minutes: Int, val legality_status: String, val status: String)
data class NavigationDto(
    val parking_id: String,
    val zone_name: String,
    val entrance_name: String,
    val entrance_lat: Double,
    val entrance_lng: Double,
    val source: String = "",
    val travel_mode: String = "DRIVE",
    val travel_mode_supported: Boolean = true,
    val mode_notice: String? = null,
    val distance_meters: Int,
    val duration_seconds: Int? = null,
    val drive_eta_minutes: Int?,
    val turn_instruction: String,
    val steps: List<RouteStepDto> = emptyList(),
    val waypoints: List<List<Double>>,
    val routing_available: Boolean,
    val is_straight_line_approx: Boolean = true,
)
data class DiscoverRespDto(val locality: String, val corridor: String, val road_segments: List<RoadSegmentDto>)
data class RoadSegmentDto(val id: String, val name: String, val is_main_road: Boolean, val points: List<List<Double>>)
data class AnalyticsSummaryDto(val total_mapped_pockets: Int, val legally_verified_pockets: Int, val currently_reported_open: Int, val community_reports_count: Int, val total_parking_sessions: Int, val avg_user_reported_search_minutes: Double?)
data class AnalyticsReportDto(val id: String, val pocket_id: String, val reporter_type: String, val report_type: String, val vehicle_category: String, val available_spaces: Int?, val duplicate_flagged: Boolean, val confirmations: Int, val status: String, val note: String, val created_at: String)
data class MunicipalAnalyticsDto(val is_demo_data: Boolean, val summary: AnalyticsSummaryDto, val pockets: List<ParkingZoneDto>, val recent_reports: List<AnalyticsReportDto>)

/**
 * Unified Retrofit API Client (`ParkarApiService.kt`) connecting parking discovery,
 * Google Routes / OSRM proxy, backend Gemini AI Vision/Signs, Predictions, and Reports.
 * Never embeds any cloud AI or Google Maps web service keys inside APK.
 */
interface ParkarApiService {
    @GET("api/v1/health")
    suspend fun health(): Response<HealthDto>

    @GET("api/v1/configuration")
    suspend fun getConfiguration(@Query("verify_ai") verifyAi: Boolean = false): Response<ConfigRespDto>

    @POST("api/v1/auth/login")
    suspend fun login(@Body body: LoginReqDto): Response<TokenDto>

    @POST("api/v1/auth/register")
    suspend fun register(@Body body: RegisterReqDto): Response<TokenDto>

    @PUT("api/v1/auth/profile")
    suspend fun updateProfile(@Header("Authorization") bearer: String, @Body body: ProfileUpdateReqDto): Response<UserDto>

    @GET("api/v1/parking/nearby")
    suspend fun getNearbyParking(
        @Query("lat") lat: Double,
        @Query("lng") lng: Double,
        @Query("radius_m") radiusM: Double = 15000.0,
        @Query("vehicle") vehicle: String = "CAR",
    ): Response<List<ParkingZoneDto>>

    @GET("api/v1/parking/recommendations")
    suspend fun getRecommendations(
        @Query("lat") lat: Double,
        @Query("lng") lng: Double,
        @Query("vehicle") vehicle: String,
        @Query("radius_m") radiusM: Int,
        @Query("include_routes") includeRoutes: Boolean = true,
    ): Response<RecommendationsRespDto>

    @POST("api/v1/routes/compute")
    suspend fun computeRoute(@Body body: RouteComputeReqDto): Response<RouteRespDto>

    @Multipart
    @POST("api/v1/vision/analyze")
    suspend fun analyzeVisionScene(
        @Header("Authorization") bearer: String?,
        @Part image: MultipartBody.Part,
        @Part("zone_id") zoneId: RequestBody?,
        @Part("consent_given") consentGiven: RequestBody,
    ): Response<VisionAnalyzeRespDto>

    @Multipart
    @POST("api/v1/vision/signs")
    suspend fun analyzeParkingSign(
        @Header("Authorization") bearer: String?,
        @Part image: MultipartBody.Part,
        @Part("zone_id") zoneId: RequestBody?,
        @Part("consent_given") consentGiven: RequestBody,
    ): Response<SignAnalyzeRespDto>

    @DELETE("api/v1/vision/observations/{id}")
    suspend fun deleteObservation(
        @Header("Authorization") bearer: String?,
        @Path("id") obsId: String,
    ): Response<Map<String, Any>>

    @GET("api/v1/predictions/{id}")
    suspend fun getPrediction(
        @Path("id") zoneId: String,
        @Query("arrival_minutes") arrivalMinutes: Int = 10,
    ): Response<PredictionRespDto>

    @GET("api/v1/ai/side-lanes")
    suspend fun getRankedSideLanes(
        @Query("lat") lat: Double,
        @Query("lng") lng: Double,
        @Query("heading_deg") headingDeg: Float?,
        @Query("vehicle") vehicle: String,
    ): Response<SideLanesRespDto>

    @POST("api/v1/parking/report")
    suspend fun submitReport(@Header("Authorization") bearer: String?, @Body body: ReportReqDto): Response<ReportRespDto>

    @POST("api/v1/parking/report/{id}/confirm")
    suspend fun confirmExistingReport(@Path("id") reportId: String): Response<Map<String, Any>>

    @Multipart
    @POST("api/v1/shopkeeper/report")
    suspend fun uploadShopkeeperReport(
        @Header("Authorization") bearer: String?,
        @Part("zone_id") zoneId: RequestBody,
        @Part("reported_spaces") spaces: RequestBody,
        @Part("vehicle_category") vehicle: RequestBody,
        @Part("note") note: RequestBody,
        @Part photo: MultipartBody.Part?,
    ): Response<ReportRespDto>

    @POST("api/v1/parking/confirm")
    suspend fun confirmParked(@Header("Authorization") bearer: String?, @Body body: ConfirmParkReqDto): Response<ConfirmParkRespDto>

    @POST("api/v1/parking/leave")
    suspend fun leaveParked(@Header("Authorization") bearer: String?, @Body body: LeaveParkReqDto): Response<LeaveParkRespDto>

    @GET("api/v1/user/history")
    suspend fun getHistory(@Header("Authorization") bearer: String?): Response<List<SessionDto>>

    @DELETE("api/v1/user/history/{id}")
    suspend fun deleteHistory(@Header("Authorization") bearer: String?, @Path("id") sessionId: String): Response<Map<String, Any>>

    @GET("api/v1/navigation/{id}")
    suspend fun getNavigation(
        @Path("id") zoneId: String,
        @Query("from_lat") lat: Double,
        @Query("from_lng") lng: Double,
        @Query("vehicle") vehicle: String = "CAR",
    ): Response<NavigationDto>

    @GET("api/v1/live/discover")
    suspend fun discoverLive(@Query("lat") lat: Double, @Query("lng") lng: Double): Response<DiscoverRespDto>

    @GET("api/v1/municipal/analytics")
    suspend fun getMunicipalAnalytics(): Response<MunicipalAnalyticsDto>

    companion object {
        fun create(baseUrl: String, client: OkHttpClient): ParkarApiService {
            val clean = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
            return Retrofit.Builder()
                .baseUrl(clean)
                .client(client)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(ParkarApiService::class.java)
        }
    }
}
