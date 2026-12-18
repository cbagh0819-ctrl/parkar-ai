package com.parkar.ai.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.parkar.ai.BuildConfig
import com.parkar.ai.data.local.CachedZoneEntity
import com.parkar.ai.data.local.ParkarPreferencesStore
import com.parkar.ai.data.local.ParkarRoomDatabase
import com.parkar.ai.data.local.ParkingSessionEntity
import com.parkar.ai.data.local.QueuedReportEntity
import com.parkar.ai.data.remote.ConfirmParkReqDto
import com.parkar.ai.data.remote.LeaveParkReqDto
import com.parkar.ai.data.remote.LoginReqDto
import com.parkar.ai.data.remote.ParkarApiService
import com.parkar.ai.data.remote.ParkingZoneDto
import com.parkar.ai.data.remote.ProfileUpdateReqDto
import com.parkar.ai.data.remote.RegisterReqDto
import com.parkar.ai.data.remote.ReportReqDto
import com.parkar.ai.data.remote.RouteComputeReqDto
import com.parkar.ai.data.sync.ParkarSyncWorker
import com.parkar.ai.domain.availability.ParkingAvailabilityEngine
import com.parkar.ai.domain.model.CommunityReport
import com.parkar.ai.domain.model.DiscoveryOutcome
import com.parkar.ai.domain.model.GeoPoint
import com.parkar.ai.domain.model.ImpactStats
import com.parkar.ai.domain.model.LegalityStatus
import com.parkar.ai.domain.model.LiveRouteOutput
import com.parkar.ai.domain.model.ParkingRule
import com.parkar.ai.domain.model.ParkingSessionItem
import com.parkar.ai.domain.model.ParkingZone
import com.parkar.ai.domain.model.RecommendationResult
import com.parkar.ai.domain.model.ReportKind
import com.parkar.ai.domain.model.RoadSegment
import com.parkar.ai.domain.model.RouteStepItem
import com.parkar.ai.domain.model.ScannerBearingCandidate
import com.parkar.ai.domain.model.SideLaneEntrance
import com.parkar.ai.domain.model.UserProfile
import com.parkar.ai.domain.model.VehicleCategory
import com.parkar.ai.location.LocationTracker
import com.parkar.ai.parking.ParkingDiscoveryManager
import com.parkar.ai.parking.ParkingRecommendationEngine
import com.parkar.ai.parking.ParkingRulesEngine
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

/**
 * Unified Offline-First Repository (Room + DataStore + Retrofit + WorkManager + OSM + Google Routes/AI Proxy).
 */
class ParkarRepository(private val context: Context? = null) {

    val rulesEngine = ParkingRulesEngine()
    val availabilityEngine = ParkingAvailabilityEngine(staleThresholdMinutes = 15L, duplicateCooldownMinutes = 3L)
    val recommendationEngine = ParkingRecommendationEngine(rulesEngine, availabilityEngine)
    val discoveryManager = ParkingDiscoveryManager(rulesEngine, availabilityEngine, recommendationEngine)
    val prefsStore: ParkarPreferencesStore? = context?.let { ParkarPreferencesStore(it) }

    var backendBaseUrl: String = BuildConfig.PARKAR_API_BASE_URL
    var backendConnected: Boolean = false
        private set
    var jwtToken: String = ""
    var lastSyncTimestampMs: Long? = null
        private set
    private val cachedRouteDistancesByZoneVehicle = mutableMapOf<String, Int>()

    private var activeSocket: WebSocket? = null

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(9000, TimeUnit.MILLISECONDS)
        .build()

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(900, TimeUnit.MILLISECONDS)
        .readTimeout(1200, TimeUnit.MILLISECONDS)
        .build()

    private fun api(): ParkarApiService = ParkarApiService.create(backendBaseUrl, httpClient)
    private fun bearerOrNull(): String? = if (jwtToken.isNotBlank()) "Bearer $jwtToken" else null

    val demoRoadSegments: List<RoadSegment> = listOf(
        RoadSegment("sit_main", "Sitabuldi Main Rd", true, listOf(GeoPoint(21.1412, 79.0784), GeoPoint(21.1436, 79.0808), GeoPoint(21.1460, 79.0829))),
        RoadSegment("sit_cross", "Residency Cross", true, listOf(GeoPoint(21.1436, 79.0778), GeoPoint(21.1436, 79.0808), GeoPoint(21.1434, 79.0840))),
        RoadSegment("sit_modi1", "Modi Lane 1", false, listOf(GeoPoint(21.1436, 79.0808), GeoPoint(21.1439, 79.0824))),
        RoadSegment("sit_modi2", "Modi Lane 2", false, listOf(GeoPoint(21.1428, 79.0801), GeoPoint(21.1431, 79.0828))),
        RoadSegment("sit_abhy", "Abhyankar Galli 3", false, listOf(GeoPoint(21.1444, 79.0815), GeoPoint(21.1446, 79.0790))),
        RoadSegment("dha_main", "West High Court Rd", true, listOf(GeoPoint(21.1380, 79.0602), GeoPoint(21.1404, 79.0622), GeoPoint(21.1428, 79.0641))),
        RoadSegment("dha_khare", "Khare Town Lane 2", false, listOf(GeoPoint(21.1404, 79.0622), GeoPoint(21.1398, 79.0638))),
        RoadSegment("sad_main", "Mount Rd Main", true, listOf(GeoPoint(21.1560, 79.0764), GeoPoint(21.1585, 79.0785), GeoPoint(21.1610, 79.0804))),
        RoadSegment("sad_rear", "Mount Rear Lane", false, listOf(GeoPoint(21.1585, 79.0785), GeoPoint(21.1592, 79.0806))),
    )

    private val liveRoadSegments = mutableListOf<RoadSegment>()
    private val entrances = mutableListOf<SideLaneEntrance>()
    private val zones = mutableListOf<ParkingZone>()
    private val communityReports = mutableListOf<CommunityReport>()
    private val sessions = mutableListOf<ParkingSessionItem>()
    private var totalBackendSessionsCount: Int? = null
    private var avgBackendSearchMins: Double? = null

    init {
        seedNagpurDevFixtures()
    }

    fun isNetworkOnline(): Boolean {
        val ctx = context ?: return false
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    fun allRoadSegments(): List<RoadSegment> = demoRoadSegments + liveRoadSegments
    fun getAllZones(): List<ParkingZone> = zones.toList()
    fun getEntrances(): List<SideLaneEntrance> = entrances.toList()
    fun getCommunityFeed(): List<CommunityReport> = communityReports.toList()
    fun getSessions(): List<ParkingSessionItem> = sessions.toList()

    fun seedNagpurDevFixtures() {
        val now = System.currentTimeMillis()
        entrances.clear()
        zones.clear()

        entrances.addAll(
            listOf(
                SideLaneEntrance("ent_modi_1", "nagpur", "Sitabuldi", "Modi Lane No. 1 Entrance", GeoPoint(21.1437, 79.0811), 78f, 6.2, "Side lane entrance off Sitabuldi Main Rd (Demo)", true),
                SideLaneEntrance("ent_modi_2", "nagpur", "Sitabuldi", "Modi Lane No. 2 Entrance", GeoPoint(21.1430, 79.0812), 85f, 6.8, "Cross pocket behind Tilak Statue (Demo)", true),
                SideLaneEntrance("ent_abhyankar_3", "nagpur", "Sitabuldi", "Abhyankar Galli 3 Entry", GeoPoint(21.1445, 79.0802), 268f, 3.4, "Narrow 2W & cycle alley (Demo)", true),
                SideLaneEntrance("ent_unverified_alley", "nagpur", "Sitabuldi", "Market Cutout (UNVERIFIED)", GeoPoint(21.1441, 79.0809), 15f, 5.2, "Unverified side alley (Demo)", true),
                SideLaneEntrance("ent_khare_2", "nagpur", "Dharampeth", "Khare Town Lane No. 2 Entry", GeoPoint(21.1401, 79.0627), 110f, 6.0, "Off West High Court Rd (Demo)", true),
                SideLaneEntrance("ent_shivaji_4", "nagpur", "Dharampeth", "Shivaji Nagar Lane 4 Entry", GeoPoint(21.1414, 79.0616), 295f, 6.5, "Residential-commercial side pocket (Demo)", true),
                SideLaneEntrance("ent_mount_rear", "nagpur", "Sadar", "Mount Rd Rear Service Entry", GeoPoint(21.1588, 79.0791), 62f, 6.4, "Service lane off Mount Rd (Demo)", true),
                SideLaneEntrance("ent_kingsway_p", "nagpur", "Sadar", "Kingsway Side Pocket Entry", GeoPoint(21.1576, 79.0794), 108f, 7.2, "Near Liberty Cinema (Demo)", true),
            )
        )

        val allVehicles = setOf(VehicleCategory.CAR, VehicleCategory.TWO_WHEELER, VehicleCategory.BICYCLE)
        val twoWCycle = setOf(VehicleCategory.TWO_WHEELER, VehicleCategory.BICYCLE)
        val exp = now + 90L * 24 * 3600_000L

        zones.addAll(
            listOf(
                ParkingZone("pkt_modi_1", "ent_modi_1", "nagpur", "Sitabuldi", "Modi Lane No. 1 Side Bay (DEMO)", GeoPoint(21.1439, 79.0822), 1, 10, 5, 5, now - 4 * 60_000L, "SHOPKEEPER_DEMO", allVehicles, true, "Demo Free Bay", ParkingRule("pkt_modi_1", "nagpur", true, allVehicles, 0, 24, false, false, "Marked curb bay (Demo)", now, exp, "DEMO_NMC_FIXTURE", true), true),
                ParkingZone("pkt_modi_2", "ent_modi_2", "nagpur", "Sitabuldi", "Modi Lane No. 2 Bay (DEMO)", GeoPoint(21.1431, 79.0825), 2, 12, 6, 6, now - 11 * 60_000L, "DRIVER_DEMO", allVehicles, true, "Demo Free Bay", ParkingRule("pkt_modi_2", "nagpur", true, allVehicles, 0, 24, false, false, "Marked curb bay (Demo)", now, exp, "DEMO_NMC_FIXTURE", true), true),
                ParkingZone("pkt_abhyankar_2w", "ent_abhyankar_3", "nagpur", "Sitabuldi", "Abhyankar Galli 3 — 2W Pocket (DEMO)", GeoPoint(21.1446, 79.0794), 2, 20, 7, 13, now - 7 * 60_000L, "SHOPKEEPER_DEMO", twoWCycle, true, "2W / Cycle Only", ParkingRule("pkt_abhyankar_2w", "nagpur", true, twoWCycle, 0, 24, false, false, "Two-Wheeler & Bicycle only (Demo)", now, exp, "DEMO_NMC_FIXTURE", true), true),
                ParkingZone("pkt_unverified_alley", "ent_unverified_alley", "nagpur", "Sitabuldi", "Market Cutout Alley — UNVERIFIED", GeoPoint(21.1442, 79.0810), 1, null, 0, 0, null, "UNVERIFIED", allVehicles, false, "Unverified", ParkingRule("pkt_unverified_alley", "nagpur", false, allVehicles, 0, 24, false, false, "No verified municipal permission", null, null, "NONE_UNVERIFIED", true), true),
                ParkingZone("pkt_khare_2", "ent_khare_2", "nagpur", "Dharampeth", "Khare Town Lane No. 2 Bay (DEMO)", GeoPoint(21.1398, 79.0634), 1, 9, 4, 5, now - 5 * 60_000L, "SHOPKEEPER_DEMO", allVehicles, true, "Demo Free Bay", ParkingRule("pkt_khare_2", "nagpur", true, allVehicles, 0, 24, false, false, "Marked curb bay (Demo)", now, exp, "DEMO_NMC_FIXTURE", true), true),
                ParkingZone("pkt_shivaji_4", "ent_shivaji_4", "nagpur", "Dharampeth", "Shivaji Nagar Lane 4 (DEMO)", GeoPoint(21.1415, 79.0612), 2, 11, 5, 6, null, "DEMO_SURVEY", allVehicles, true, "Demo Free Bay", ParkingRule("pkt_shivaji_4", "nagpur", true, allVehicles, 6, 22, false, false, "Daytime parking 06:00–22:00 (Demo)", now, exp, "DEMO_NMC_FIXTURE", true), true),
                ParkingZone("pkt_mount_rear", "ent_mount_rear", "nagpur", "Sadar", "Mount Rd Rear Service Bay (DEMO)", GeoPoint(21.1591, 79.0799), 1, 10, 4, 6, now - 3 * 60_000L, "SHOPKEEPER_DEMO", allVehicles, true, "Demo Free Bay", ParkingRule("pkt_mount_rear", "nagpur", true, allVehicles, 0, 24, false, false, "Service lane bay (Demo)", now, exp, "DEMO_NMC_FIXTURE", true), true),
                ParkingZone("pkt_kingsway_p", "ent_kingsway_p", "nagpur", "Sadar", "Kingsway Side Pocket (DEMO)", GeoPoint(21.1574, 79.0804), 2, 14, 7, 7, now - 12 * 60_000L, "DRIVER_DEMO", allVehicles, true, "Demo Paid ₹20", ParkingRule("pkt_kingsway_p", "nagpur", true, allVehicles, 0, 24, false, false, "Designated pocket (Demo)", now, exp, "DEMO_NMC_FIXTURE", true), true),
            )
        )
    }

    suspend fun discoverWorkingBackend(): Boolean {
        val candidates = listOf(backendBaseUrl.trimEnd('/'), "http://127.0.0.1:8000", "http://10.0.2.2:8000").distinct()
        for (url in candidates) {
            if (url.isBlank()) continue
            try {
                val req = Request.Builder().url("$url/api/v1/health").build()
                probeClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val obj = JSONObject(resp.body?.string() ?: "{}")
                        if (obj.optString("status") == "ok") {
                            backendBaseUrl = url
                            backendConnected = true
                            prefsStore?.setBackendUrl(url)
                            return true
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        backendConnected = false
        return false
    }

    fun connectWebSocket(onEvent: (String) -> Unit) {
        if (!backendConnected) return
        closeWebSocket()
        val wsUrl = backendBaseUrl.trimEnd('/').replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + "/api/v1/ws/live"
        try {
            activeSocket = httpClient.newWebSocket(
                Request.Builder().url(wsUrl).build(),
                object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        onEvent(text)
                    }
                },
            )
        } catch (_: Exception) {
        }
    }

    fun closeWebSocket() {
        try {
            activeSocket?.close(1000, "closed")
        } catch (_: Exception) {
        }
        activeSocket = null
    }

    suspend fun login(email: String, password: String): Pair<Boolean, String> {
        if (!backendConnected && !discoverWorkingBackend()) return false to "Backend offline — login requires server connection."
        return try {
            val resp = api().login(LoginReqDto(email.trim(), password))
            if (resp.isSuccessful && resp.body() != null) {
                val b = resp.body()!!
                jwtToken = b.access_token
                prefsStore?.setAuthSession(b.access_token, b.user.id, b.user.name, b.user.email, b.user.role)
                true to "Signed in as ${b.user.name} (${b.user.role})"
            } else {
                false to "Invalid credentials"
            }
        } catch (e: Exception) {
            false to (e.message ?: "Login error")
        }
    }

    suspend fun register(name: String, email: String, password: String, role: String, vehicle: VehicleCategory): Pair<Boolean, String> {
        if (!backendConnected && !discoverWorkingBackend()) return false to "Backend offline — registration requires server connection."
        return try {
            val resp = api().register(RegisterReqDto(name, email.trim(), password, role, toBackendVehicle(vehicle)))
            if (resp.isSuccessful && resp.body() != null) {
                val b = resp.body()!!
                jwtToken = b.access_token
                prefsStore?.setAuthSession(b.access_token, b.user.id, b.user.name, b.user.email, b.user.role)
                true to "Account created & signed in as ${b.user.name}"
            } else {
                false to "Registration failed (${resp.code()})"
            }
        } catch (e: Exception) {
            false to (e.message ?: "Registration error")
        }
    }

    suspend fun updateProfileRemoteAndLocal(name: String, vehicle: VehicleCategory, langCode: String): UserProfile? {
        prefsStore?.updateProfile(name)
        val bearer = bearerOrNull()
        if (bearer != null && backendConnected) {
            try {
                val resp = api().updateProfile(bearer, ProfileUpdateReqDto(name, toBackendVehicle(vehicle), langCode))
                if (resp.isSuccessful && resp.body() != null) {
                    val u = resp.body()!!
                    return UserProfile(u.id, u.name, u.email, u.role, true)
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    suspend fun syncAllFromBackend(lat: Double, lng: Double, vehicle: VehicleCategory): Boolean {
        if (!backendConnected && !discoverWorkingBackend()) return false
        return try {
            val analyticsResp = api().getMunicipalAnalytics()
            if (analyticsResp.isSuccessful && analyticsResp.body() != null) {
                val body = analyticsResp.body()!!
                totalBackendSessionsCount = body.summary.total_parking_sessions
                avgBackendSearchMins = body.summary.avg_user_reported_search_minutes
                mergeZoneDtos(body.pockets)

                communityReports.clear()
                body.recent_reports.forEach { r ->
                    val zName = zones.firstOrNull { it.id == r.pocket_id }?.name ?: r.pocket_id
                    communityReports.add(
                        CommunityReport(
                            id = r.id,
                            zoneId = r.pocket_id,
                            zoneName = zName,
                            reporterType = r.reporter_type,
                            reportKind = runCatching { ReportKind.valueOf(r.report_type) }.getOrDefault(ReportKind.FREE_SPACES),
                            vehicleCategory = fromBackendVehicle(r.vehicle_category),
                            availableSpaces = r.available_spaces,
                            note = r.note,
                            hasPhotoEvidence = false,
                            confirmations = r.confirmations,
                            timestampMs = System.currentTimeMillis(),
                            isDuplicateFlagged = r.duplicate_flagged,
                        )
                    )
                }
            }
            val histResp = api().getHistory(bearerOrNull())
            if (histResp.isSuccessful && histResp.body() != null) {
                val hList = histResp.body()!!
                if (hList.isNotEmpty()) {
                    sessions.clear()
                    hList.forEach { s ->
                        sessions.add(
                            ParkingSessionItem(
                                id = s.id,
                                zoneId = s.zone_id,
                                zoneName = s.zone_name,
                                corridor = s.corridor,
                                vehicleCategory = fromBackendVehicle(s.vehicle_category),
                                entryTimeMs = System.currentTimeMillis(),
                                exitTimeMs = if (s.exit_time != null) System.currentTimeMillis() else null,
                                durationMinutes = s.duration_minutes,
                                legalityStatus = runCatching { LegalityStatus.valueOf(s.legality_status) }.getOrDefault(LegalityStatus.LEGAL_VERIFIED),
                                status = s.status,
                            )
                        )
                    }
                }
            }
            persistZonesToRoom()
            lastSyncTimestampMs = System.currentTimeMillis()
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun discoverLiveOsmStreets(lat: Double, lng: Double): String? {
        if (backendConnected || discoverWorkingBackend()) {
            try {
                val resp = api().discoverLive(lat, lng)
                if (resp.isSuccessful && resp.body() != null) {
                    val d = resp.body()!!
                    val existingIds = liveRoadSegments.map { it.id }.toMutableSet()
                    d.road_segments.forEach { seg ->
                        if (seg.id !in existingIds) {
                            liveRoadSegments.add(RoadSegment(seg.id, seg.name, seg.is_main_road, seg.points.map { GeoPoint(it[0], it[1]) }))
                            existingIds.add(seg.id)
                        }
                    }
                    syncAllFromBackend(lat, lng, VehicleCategory.CAR)
                    return d.locality
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    suspend fun fetchRouteToZone(
        zoneId: String,
        from: GeoPoint,
        to: GeoPoint,
        vehicle: VehicleCategory = VehicleCategory.CAR,
    ): LiveRouteOutput {
        if (backendConnected || discoverWorkingBackend()) {
            try {
                val resp = api().computeRoute(
                    RouteComputeReqDto(
                        from_lat = from.lat,
                        from_lng = from.lng,
                        to_lat = to.lat,
                        to_lng = to.lng,
                        zone_id = zoneId,
                        vehicle_category = toBackendVehicle(vehicle),
                    )
                )
                if (resp.isSuccessful && resp.body() != null) {
                    val n = resp.body()!!
                    if (n.routing_available) {
                        cachedRouteDistancesByZoneVehicle["$zoneId:${vehicle.name}"] = n.distance_meters
                    }
                    return LiveRouteOutput(
                        waypoints = n.waypoints.map { GeoPoint(it[0], it[1]) },
                        distanceMeters = n.distance_meters,
                        durationSeconds = n.duration_seconds,
                        estimatedMinutes = n.drive_eta_minutes,
                        turnInstruction = n.turn_instruction,
                        steps = n.steps.map { RouteStepItem(it.instruction, it.maneuver, it.distance_meters) },
                        routingAvailable = n.routing_available,
                        isStraightLineApprox = n.is_straight_line_approx,
                        sourceLabel = n.source,
                        modeNotice = n.mode_notice,
                    )
                }
            } catch (_: Exception) {
            }
        }
        val d = LocationTracker.haversineMeters(from, to).roundToInt()
        return LiveRouteOutput(
            waypoints = listOf(from, to),
            distanceMeters = d,
            durationSeconds = null,
            estimatedMinutes = null,
            turnInstruction = "Approx straight-line ~${d}m (routing service offline)",
            steps = emptyList(),
            routingAvailable = false,
            isStraightLineApprox = true,
            sourceLabel = "STRAIGHT_LINE_APPROX_FALLBACK",
            modeNotice = "Offline or routing server unreachable — straight-line approximate distance shown.",
        )
    }

    suspend fun syncServerRecommendationsAndRoutes(
        userLocation: GeoPoint,
        vehicle: VehicleCategory,
        radiusMeters: Int,
    ): LiveRouteOutput? {
        if (!backendConnected && !discoverWorkingBackend()) return null
        return try {
            val resp = api().getRecommendations(
                lat = userLocation.lat,
                lng = userLocation.lng,
                vehicle = toBackendVehicle(vehicle),
                radiusM = radiusMeters,
                includeRoutes = true,
            )
            val body = resp.body() ?: return null
            val list = listOfNotNull(body.best_recommendation) + body.alternatives
            mergeZoneDtos(list + body.unverified_alternatives)
            list.forEach { dto ->
                dto.route_distance_meters?.let { rd ->
                    cachedRouteDistancesByZoneVehicle["${dto.id}:${vehicle.name}"] = rd
                }
            }
            body.best_route?.let { br ->
                LiveRouteOutput(
                    waypoints = br.waypoints.map { GeoPoint(it[0], it[1]) },
                    distanceMeters = br.distance_meters,
                    durationSeconds = br.duration_seconds,
                    estimatedMinutes = br.drive_eta_minutes,
                    turnInstruction = br.turn_instruction,
                    steps = br.steps.map { RouteStepItem(it.instruction, it.maneuver, it.distance_meters) },
                    routingAvailable = br.routing_available,
                    isStraightLineApprox = br.is_straight_line_approx,
                    sourceLabel = br.source,
                    modeNotice = br.mode_notice,
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    fun discoverBestParking(
        userLocation: GeoPoint,
        vehicle: VehicleCategory,
        maxRadiusMeters: Int = 2000,
        corridorFilter: String? = null,
        searchQuery: String = "",
    ): DiscoveryOutcome {
        val routeMap = mutableMapOf<String, Int>()
        zones.forEach { z ->
            cachedRouteDistancesByZoneVehicle["${z.id}:${vehicle.name}"]?.let { routeMap[z.id] = it }
        }
        return discoveryManager.discover(
            userLocation = userLocation,
            vehicle = vehicle,
            zones = zones,
            entrancesById = entrances.associateBy { it.id },
            recentReports = communityReports,
            maxRadiusMeters = maxRadiusMeters,
            corridorFilter = corridorFilter,
            searchQuery = searchQuery,
            routeDistancesByZoneId = routeMap,
        )
    }

    fun recommendZones(
        userLocation: GeoPoint,
        vehicle: VehicleCategory,
        corridorFilter: String? = null,
        searchQuery: String = "",
        maxDistanceMeters: Int? = null,
    ): List<RecommendationResult> {
        val entMap = entrances.associateBy { it.id }
        val filtered = zones.filter { z ->
            val corrOk = corridorFilter.isNullOrBlank() || corridorFilter == "All" || z.corridor.equals(corridorFilter, ignoreCase = true)
            val qOk = searchQuery.isBlank() || z.name.contains(searchQuery, ignoreCase = true) || z.corridor.contains(searchQuery, ignoreCase = true)
            val distOk = maxDistanceMeters == null || LocationTracker.haversineMeters(userLocation, z.location) <= maxDistanceMeters
            corrOk && qOk && distOk
        }
        val routeMap = mutableMapOf<String, Int>()
        filtered.forEach { z ->
            cachedRouteDistancesByZoneVehicle["${z.id}:${vehicle.name}"]?.let { routeMap[z.id] = it }
        }
        return recommendationEngine.recommend(userLocation, vehicle, filtered, entMap, communityReports, routeMap)
    }

    fun scanCandidatesByBearing(
        userLocation: GeoPoint,
        headingDeg: Float,
        vehicle: VehicleCategory,
    ): List<ScannerBearingCandidate> {
        return recommendationEngine.scanCandidatesByBearing(
            userLocation = userLocation,
            compassHeadingDeg = headingDeg,
            vehicle = vehicle,
            zones = zones,
            entrancesById = entrances.associateBy { it.id },
            recentReports = communityReports,
        )
    }

    suspend fun submitCommunityReport(
        reporterId: String,
        reporterType: String,
        zoneId: String,
        reportKind: ReportKind,
        vehicle: VehicleCategory,
        availableSpaces: Int?,
        note: String,
        photoFile: File? = null,
    ): Pair<Boolean, String> {
        val idx = zones.indexOfFirst { it.id == zoneId }
        if (idx < 0) return false to "Parking zone not found"
        val zone = zones[idx]

        val (report, validLocal) = availabilityEngine.buildReport(
            reporterId = reporterId,
            reporterType = reporterType,
            zone = zone,
            reportKind = reportKind,
            vehicleCategory = vehicle,
            availableSpaces = availableSpaces,
            note = note,
            hasPhotoEvidence = photoFile != null,
            photoLocalPath = photoFile?.absolutePath,
        )
        if (!validLocal) {
            return false to "Duplicate or out-of-range report blocked to protect data accuracy."
        }

        val now = System.currentTimeMillis()
        if ((reportKind == ReportKind.FREE_SPACES || reportKind == ReportKind.OCCUPIED) && availableSpaces != null) {
            val cap = zone.totalCapacity ?: (availableSpaces + zone.reportedOccupied)
            zones[idx] = zone.copy(
                reportedAvailable = availableSpaces.coerceIn(0, cap),
                reportedOccupied = (cap - availableSpaces).coerceAtLeast(0),
                lastReportTimestampMs = now,
                dataSource = if (reporterType == "SHOPKEEPER") "SHOPKEEPER_LIVE" else "DRIVER_LIVE",
            )
        }
        communityReports.add(0, report)

        var synced = false
        if (backendConnected || discoverWorkingBackend()) {
            try {
                if (reporterType == "SHOPKEEPER") {
                    val photoPart = photoFile?.takeIf { it.exists() }?.let { f ->
                        MultipartBody.Part.createFormData("photo", f.name, f.asRequestBody("image/jpeg".toMediaType()))
                    }
                    val resp = api().uploadShopkeeperReport(
                        bearer = bearerOrNull(),
                        zoneId = zone.id.toRequestBody("text/plain".toMediaType()),
                        spaces = (availableSpaces ?: 0).toString().toRequestBody("text/plain".toMediaType()),
                        vehicle = toBackendVehicle(vehicle).toRequestBody("text/plain".toMediaType()),
                        note = note.toRequestBody("text/plain".toMediaType()),
                        photo = photoPart,
                    )
                    synced = resp.isSuccessful
                } else {
                    val resp = api().submitReport(
                        bearerOrNull(),
                        ReportReqDto(zone.id, reportKind.name, toBackendVehicle(vehicle), availableSpaces, note),
                    )
                    synced = resp.isSuccessful && resp.body()?.accepted == true
                }
            } catch (_: Exception) {
            }
        }

        context?.let { ctx ->
            try {
                val dao = ParkarRoomDatabase.getInstance(ctx).parkarDao()
                dao.insertQueuedReport(
                    QueuedReportEntity(
                        id = report.id,
                        zoneId = zone.id,
                        reporterType = reporterType,
                        reportKind = reportKind.name,
                        vehicleCode = toBackendVehicle(vehicle),
                        availableSpaces = availableSpaces,
                        note = note,
                        photoLocalPath = photoFile?.absolutePath,
                        createdAtMs = now,
                        synced = synced,
                    )
                )
                persistZonesToRoom()
                if (!synced) {
                    val req = OneTimeWorkRequestBuilder<ParkarSyncWorker>()
                        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                        .setInputData(workDataOf("baseUrl" to backendBaseUrl))
                        .build()
                    WorkManager.getInstance(ctx).enqueueUniqueWork("parkar_sync", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
                }
            } catch (_: Exception) {
            }
        }
        return true to if (synced) "Report submitted & saved to backend." else "Offline: report queued locally for sync."
    }

    suspend fun confirmExistingReport(reportId: String) {
        val idx = communityReports.indexOfFirst { it.id == reportId }
        if (idx >= 0) {
            val r = communityReports[idx]
            communityReports[idx] = r.copy(confirmations = r.confirmations + 1)
        }
        if (backendConnected) {
            runCatching { api().confirmExistingReport(reportId) }
        }
    }

    suspend fun confirmParkedSession(zoneId: String, vehicle: VehicleCategory, searchMins: Double? = null): Pair<ParkingSessionItem?, String> {
        if (sessions.any { it.status == "ACTIVE" }) {
            return null to "Active parking session already open. Tap 'I Left' before starting another."
        }
        val idx = zones.indexOfFirst { it.id == zoneId }
        if (idx < 0) return null to "Parking zone not found"
        val z = zones[idx]
        val legality = rulesEngine.evaluate(z, vehicle)
        if (legality.status != LegalityStatus.LEGAL_VERIFIED) {
            return null to "Blocked: ${legality.explanation}"
        }

        val now = System.currentTimeMillis()
        var sessionId = "sess_$now"
        if (backendConnected || discoverWorkingBackend()) {
            try {
                val resp = api().confirmParked(bearerOrNull(), ConfirmParkReqDto(z.id, toBackendVehicle(vehicle), searchMins))
                if (!resp.isSuccessful) {
                    return null to "Server rejected parking confirmation (${resp.code()})"
                }
                resp.body()?.let { sessionId = it.session_id }
            } catch (_: Exception) {
            }
        }

        zones[idx] = z.copy(
            reportedAvailable = (z.reportedAvailable - 1).coerceAtLeast(0),
            reportedOccupied = z.reportedOccupied + 1,
            lastReportTimestampMs = now,
            dataSource = "DRIVER_SESSION_ACTIVE",
        )
        val item = ParkingSessionItem(
            id = sessionId,
            zoneId = z.id,
            zoneName = z.name,
            corridor = z.corridor,
            vehicleCategory = vehicle,
            entryTimeMs = now,
            exitTimeMs = null,
            durationMinutes = 0,
            legalityStatus = legality.status,
            status = "ACTIVE",
        )
        sessions.add(0, item)
        prefsStore?.setActiveSession(sessionId, z.id, z.name, now)

        context?.let { ctx ->
            runCatching {
                ParkarRoomDatabase.getInstance(ctx).parkarDao().upsertSession(
                    ParkingSessionEntity(item.id, item.zoneId, item.zoneName, item.corridor, vehicle.name, now, null, 0, item.legalityStatus.name, "ACTIVE")
                )
            }
        }
        return item to "Session started at ${z.name}"
    }

    suspend fun leaveActiveSession(): Pair<ParkingSessionItem?, String> {
        val activeIdx = sessions.indexOfFirst { it.status == "ACTIVE" }
        val active = sessions.getOrNull(activeIdx) ?: return null to "No active parking session"

        val now = System.currentTimeMillis()
        val durMins = ((now - active.entryTimeMs) / 60_000L).toInt().coerceAtLeast(1)

        if (backendConnected || discoverWorkingBackend()) {
            runCatching { api().leaveParked(bearerOrNull(), LeaveParkReqDto(active.id, active.zoneId)) }
        }

        val zIdx = zones.indexOfFirst { it.id == active.zoneId }
        if (zIdx >= 0) {
            val z = zones[zIdx]
            val cap = z.totalCapacity ?: 999
            zones[zIdx] = z.copy(
                reportedAvailable = (z.reportedAvailable + 1).coerceAtMost(cap),
                reportedOccupied = (z.reportedOccupied - 1).coerceAtLeast(0),
                lastReportTimestampMs = now,
                dataSource = "DRIVER_SESSION_LEFT",
            )
        }

        val closed = active.copy(exitTimeMs = now, durationMinutes = durMins, status = "COMPLETED")
        sessions[activeIdx] = closed
        prefsStore?.clearActiveSession()
        context?.let { ctx ->
            runCatching {
                ParkarRoomDatabase.getInstance(ctx).parkarDao().upsertSession(
                    ParkingSessionEntity(closed.id, closed.zoneId, closed.zoneName, closed.corridor, closed.vehicleCategory.name, closed.entryTimeMs, now, durMins, closed.legalityStatus.name, "COMPLETED")
                )
            }
        }
        return closed to "Checked out after ${durMins}m at ${closed.zoneName}"
    }

    suspend fun deleteHistoryItem(sessionId: String): Pair<Boolean, String> {
        val s = sessions.firstOrNull { it.id == sessionId } ?: return false to "Session not found"
        if (s.status == "ACTIVE") return false to "Tap 'I Left' before deleting an active session."
        sessions.removeAll { it.id == sessionId }
        if (backendConnected) {
            runCatching { api().deleteHistory(bearerOrNull(), sessionId) }
        }
        context?.let { ctx ->
            runCatching { ParkarRoomDatabase.getInstance(ctx).parkarDao().deleteSessionById(sessionId) }
        }
        return true to "Parking history entry removed."
    }

    fun computeImpactStats(isDemoMode: Boolean): ImpactStats {
        val verified = zones.count { it.rule.isLegallyVerifiedRecord }
        val openSum = zones.filter { it.rule.isLegallyVerifiedRecord }.sumOf { it.reportedAvailable }
        return ImpactStats(
            totalZonesMapped = zones.size,
            verifiedZonesCount = verified,
            openSpacesReported = openSum,
            communityReportsCount = communityReports.size,
            parkingSessionsCount = maxOf(sessions.size, totalBackendSessionsCount ?: 0),
            activeDiversionConfirmed = sessions.count { it.legalityStatus == LegalityStatus.LEGAL_VERIFIED },
            avgSearchMinutes = avgBackendSearchMins,
            isDemoMode = isDemoMode || zones.all { it.isDemoFixture },
        )
    }

    suspend fun persistZonesToRoom(): Int {
        val ctx = context ?: return 0
        return try {
            val entities = zones.mapNotNull { z ->
                val ent = entrances.firstOrNull { it.id == z.entranceId } ?: return@mapNotNull null
                CachedZoneEntity(
                    id = z.id,
                    entranceId = z.entranceId,
                    cityId = z.cityId,
                    corridor = z.corridor,
                    name = z.name,
                    lat = z.location.lat,
                    lng = z.location.lng,
                    entranceLat = ent.location.lat,
                    entranceLng = ent.location.lng,
                    entranceHeadingDeg = ent.entranceHeadingDeg,
                    totalCapacity = z.totalCapacity,
                    reportedAvailable = z.reportedAvailable,
                    reportedOccupied = z.reportedOccupied,
                    lastReportTsMs = z.lastReportTimestampMs,
                    dataSource = z.dataSource,
                    allowedVehiclesCsv = z.compatibleVehicles.joinToString(",") { it.name },
                    isLegallyVerified = z.rule.isLegallyVerifiedRecord,
                    isExplicitNoParking = z.rule.isExplicitNoParking,
                    isBlocked = z.rule.isBlockedOrObstruction,
                    permittedStartHour = z.rule.permittedStartHour,
                    permittedEndHour = z.rule.permittedEndHour,
                    restrictions = z.rule.restrictions,
                    authoritySource = z.rule.authoritySource,
                    feeLabel = z.feeLabel,
                    isDemoFixture = z.isDemoFixture,
                )
            }
            ParkarRoomDatabase.getInstance(ctx).parkarDao().upsertZones(entities)
            prefsStore?.setOfflineMapsSaved(true)
            entities.size
        } catch (_: Exception) {
            0
        }
    }

    suspend fun loadRoomPersistence(): Boolean {
        val ctx = context ?: return false
        return try {
            val dao = ParkarRoomDatabase.getInstance(ctx).parkarDao()
            val savedSessions = dao.getSessions()
            if (savedSessions.isNotEmpty()) {
                sessions.clear()
                savedSessions.forEach { s ->
                    sessions.add(
                        ParkingSessionItem(
                            id = s.id,
                            zoneId = s.zoneId,
                            zoneName = s.zoneName,
                            corridor = s.corridor,
                            vehicleCategory = runCatching { VehicleCategory.valueOf(s.vehicleCode) }.getOrDefault(VehicleCategory.CAR),
                            entryTimeMs = s.entryTimeMs,
                            exitTimeMs = s.exitTimeMs,
                            durationMinutes = s.durationMinutes,
                            legalityStatus = runCatching { LegalityStatus.valueOf(s.legalityStatus) }.getOrDefault(LegalityStatus.LEGAL_VERIFIED),
                            status = s.status,
                        )
                    )
                }
            }
            val cached = dao.getAllCachedZones()
            if (cached.isNotEmpty()) {
                for (c in cached) {
                    val idx = zones.indexOfFirst { it.id == c.id }
                    val cachedTs = c.lastReportTsMs?.takeIf { it > 0L }
                    if (idx >= 0) {
                        val cur = zones[idx]
                        val curTs = cur.lastReportTimestampMs ?: 0L
                        if (cachedTs != null && cachedTs >= curTs) {
                            zones[idx] = cur.copy(
                                reportedAvailable = c.reportedAvailable,
                                reportedOccupied = c.reportedOccupied,
                                lastReportTimestampMs = cachedTs,
                                dataSource = c.dataSource,
                            )
                        }
                    } else {
                        val ent = SideLaneEntrance(c.entranceId, c.cityId, c.corridor, "${c.name} Entrance", GeoPoint(c.entranceLat, c.entranceLng), c.entranceHeadingDeg, 5.0, "", c.isDemoFixture)
                        if (entrances.none { it.id == ent.id }) entrances.add(ent)
                        val allowed = c.allowedVehiclesCsv.split(",").mapNotNull { runCatching { VehicleCategory.valueOf(it) }.getOrNull() }.toSet()
                        zones.add(
                            ParkingZone(
                                id = c.id, entranceId = c.entranceId, cityId = c.cityId, corridor = c.corridor, name = c.name,
                                location = GeoPoint(c.lat, c.lng), walkBackMinutes = 2, totalCapacity = c.totalCapacity,
                                reportedOccupied = c.reportedOccupied, reportedAvailable = c.reportedAvailable,
                                lastReportTimestampMs = cachedTs, dataSource = c.dataSource,
                                compatibleVehicles = allowed.ifEmpty { setOf(VehicleCategory.CAR) },
                                hasLightingAndCctv = false, feeLabel = c.feeLabel,
                                rule = ParkingRule(c.id, c.cityId, c.isLegallyVerified, allowed, c.permittedStartHour, c.permittedEndHour, c.isExplicitNoParking, c.isBlocked, c.restrictions, cachedTs, null, c.authoritySource, c.isDemoFixture),
                                isDemoFixture = c.isDemoFixture,
                            )
                        )
                    }
                }
            }
            savedSessions.isNotEmpty() || cached.isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }

    suspend fun clearPersonalLocalData() {
        sessions.removeAll { it.status != "ACTIVE" }
        context?.let { ctx ->
            runCatching {
                val dao = ParkarRoomDatabase.getInstance(ctx).parkarDao()
                dao.clearSessions()
                dao.clearReports()
            }
        }
    }

    private fun mergeZoneDtos(dtos: List<ParkingZoneDto>) {
        val now = System.currentTimeMillis()
        for (d in dtos) {
            val allowed = d.allowed_vehicles.map { fromBackendVehicle(it) }.toSet().ifEmpty { setOf(VehicleCategory.CAR) }
            val obsTs = d.age_minutes?.let { now - it * 60_000L }
            val ent = SideLaneEntrance(d.entrance_id, d.city_id, d.corridor, "${d.name} Entrance", GeoPoint(d.entrance_lat, d.entrance_lng), d.entrance_heading_deg, 5.5, d.restrictions, d.is_demo_fixture)
            val eIdx = entrances.indexOfFirst { it.id == ent.id }
            if (eIdx >= 0) entrances[eIdx] = ent else entrances.add(ent)

            val legVer = d.legality_status == "LEGAL_VERIFIED"
            val isNo = d.legality_status == "ILLEGAL"
            val isBlk = d.legality_status == "BLOCKED"
            val z = ParkingZone(
                id = d.id, entranceId = d.entrance_id, cityId = d.city_id, corridor = d.corridor, name = d.name,
                location = GeoPoint(d.lat, d.lng), walkBackMinutes = d.walk_back_minutes, totalCapacity = d.total_capacity,
                reportedOccupied = d.reported_occupied, reportedAvailable = d.reported_available,
                lastReportTimestampMs = obsTs, dataSource = d.data_source, compatibleVehicles = allowed,
                hasLightingAndCctv = d.has_lighting_cctv, feeLabel = d.fee_label,
                rule = ParkingRule(d.id, d.city_id, legVer, allowed, 0, 24, isNo, isBlk, d.restrictions, obsTs, now + 90L * 86400_000L, d.authority_source, d.is_demo_fixture),
                isDemoFixture = d.is_demo_fixture,
            )
            val zIdx = zones.indexOfFirst { it.id == z.id }
            if (zIdx >= 0) zones[zIdx] = z else zones.add(0, z)
        }
    }

    private fun toBackendVehicle(v: VehicleCategory): String = when (v) {
        VehicleCategory.CAR -> "CAR"
        VehicleCategory.TWO_WHEELER -> "TWO_WHEELER"
        VehicleCategory.BICYCLE -> "BICYCLE"
    }

    private fun fromBackendVehicle(s: String): VehicleCategory = when (s.uppercase()) {
        "TWO_WHEELER", "MOTORCYCLE_SCOOTER" -> VehicleCategory.TWO_WHEELER
        "BICYCLE", "CYCLE" -> VehicleCategory.BICYCLE
        else -> VehicleCategory.CAR
    }
}
