package com.parkar.ai.ui.viewmodel

import android.app.Activity
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.parkar.ai.ar.ARFallbackManager
import com.parkar.ai.ar.ARNavigationEngine
import com.parkar.ai.ar.ARSessionManager
import com.parkar.ai.ar.AnchorManager
import com.parkar.ai.ar.ArGuidanceState
import com.parkar.ai.ar.FallbackDecision
import com.parkar.ai.compass.CompassTracker
import com.parkar.ai.config.AIConfiguration
import com.parkar.ai.data.local.StoredPrefs
import com.parkar.ai.data.repository.AIAnalysisRepository
import com.parkar.ai.data.repository.ParkarRepository
import com.parkar.ai.domain.model.AppLanguage
import com.parkar.ai.domain.model.ArAvailabilityStatus
import com.parkar.ai.domain.model.ArTrackingStatus
import com.parkar.ai.domain.model.AvailabilityPrediction
import com.parkar.ai.domain.model.CameraOwner
import com.parkar.ai.domain.model.CommunityReport
import com.parkar.ai.domain.model.CompassCalibration
import com.parkar.ai.domain.model.CompassTelemetry
import com.parkar.ai.domain.model.DiscoveryOutcome
import com.parkar.ai.domain.model.GeoPoint
import com.parkar.ai.domain.model.ImpactStats
import com.parkar.ai.domain.model.LocationTelemetry
import com.parkar.ai.domain.model.ParkingSessionItem
import com.parkar.ai.domain.model.ParkingZone
import com.parkar.ai.domain.model.RecommendationResult
import com.parkar.ai.domain.model.ReportKind
import com.parkar.ai.domain.model.RoadSegment
import com.parkar.ai.domain.model.RouteStepItem
import com.parkar.ai.domain.model.ScannerBearingCandidate
import com.parkar.ai.domain.model.UserProfile
import com.parkar.ai.domain.model.VehicleCategory
import com.parkar.ai.location.LocationTracker
import com.parkar.ai.location.LocationTrackingMode
import com.parkar.ai.navigation.LiveNavigationManager
import com.parkar.ai.navigation.NavigationState
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ParkarUiState(
    val prefsLoaded: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val selectedVehicle: VehicleCategory = VehicleCategory.CAR,
    val selectedRadiusMeters: Int = 2000,
    val language: AppLanguage = AppLanguage.EN,
    val userProfile: UserProfile = UserProfile(),
    val selectedCorridor: String = "All",
    val activeCityLabel: String = "Sitabuldi, Nagpur (DEMO)",
    val useDemoLocation: Boolean = true,
    val userPinnedDemoMode: Boolean = false,
    val demoLocation: GeoPoint = GeoPoint(21.1424, 79.0796),
    val locationTelemetry: LocationTelemetry = LocationTelemetry(
        lat = null,
        lng = null,
        altitudeMeters = null,
        accuracyMeters = null,
        speedMetersPerSec = 0f,
        hasFinePermission = false,
        hasCoarsePermission = false,
        hasLiveFix = false,
        updatedAtMs = 0L,
    ),
    val compassTelemetry: CompassTelemetry = CompassTelemetry(
        azimuthDeg = 0f,
        pitchDeg = 0f,
        rollDeg = 0f,
        calibration = CompassCalibration.MEDIUM,
        sensorAvailable = true,
        updatedAtMs = 0L,
    ),
    val arStatus: ArTrackingStatus = ArTrackingStatus(
        availability = ArAvailabilityStatus.CHECKING,
        isSessionRunning = false,
        trackingConfidenceLabel = "UNCHECKED",
        isTrackingGood = false,
        anchorPlaced = false,
        statusDetail = "Checking ARCore...",
    ),
    val fallbackDecision: FallbackDecision = FallbackDecision(false, true, null),
    val activeCameraOwner: CameraOwner = CameraOwner.NONE,
    val scannerCandidates: List<ScannerBearingCandidate> = emptyList(),
    val discoveryOutcome: DiscoveryOutcome = DiscoveryOutcome(2000, null, emptyList(), emptyList(), "Searching nearby parking..."),
    val recommendations: List<RecommendationResult> = emptyList(),
    val selectedZone: ParkingZone? = null,
    val selectedRecommendation: RecommendationResult? = null,
    val guidance: ArGuidanceState? = null,
    val navigationState: NavigationState = NavigationState(),
    val routeWaypoints: List<GeoPoint> = emptyList(),
    val routeDistanceMeters: Int? = null,
    val routeEtaMinutes: Int? = null,
    val routeSteps: List<RouteStepItem> = emptyList(),
    val turnInstruction: String = "Select a parking zone",
    val routingAvailable: Boolean = false,
    val isStraightLineApprox: Boolean = true,
    val routeModeNotice: String? = null,
    val roadSegments: List<RoadSegment> = emptyList(),
    val zones: List<ParkingZone> = emptyList(),
    val communityReports: List<CommunityReport> = emptyList(),
    val sessions: List<ParkingSessionItem> = emptyList(),
    val activeSession: ParkingSessionItem? = null,
    val activePrediction: AvailabilityPrediction? = null,
    val aiConfiguration: AIConfiguration = AIConfiguration(),
    val impactStats: ImpactStats = ImpactStats(0, 0, 0, 0, 0, 0, null, true),
    val searchQuery: String = "",
    val mapStatusFilter: String = "All",
    val mapMaxDistanceMeters: Int? = null,
    val backendUrl: String = "http://127.0.0.1:8000",
    val backendOnline: Boolean = false,
    val isOffline: Boolean = true,
    val lastSyncTimestampMs: Long? = null,
    val isDiscoveringOsm: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val offlineMapsSaved: Boolean = false,
    val bannerMessage: String = "",
)

class ParkarViewModel(application: Application) : AndroidViewModel(application) {
    val repository = ParkarRepository(application)
    val aiRepo = AIAnalysisRepository()
    val arSessionManager = ARSessionManager(application)
    val anchorManager = AnchorManager()
    val arNavEngine = ARNavigationEngine()
    val arFallbackManager = ARFallbackManager()
    val liveNavManager = LiveNavigationManager(application)

    private var lastOsmScanLocation: GeoPoint? = null
    private var lastAutoRouteKey: String = ""
    private var wsStarted = false

    val locationTracker = LocationTracker(application) { loc ->
        _uiState.update { st ->
            val canLive = !st.userPinnedDemoMode && (loc.hasLiveFix || loc.isManualLocation) && loc.lat != null && loc.lng != null
            st.copy(
                locationTelemetry = loc,
                useDemoLocation = if (canLive) false else st.useDemoLocation,
            )
        }
        val stNow = _uiState.value
        if (!stNow.userPinnedDemoMode && loc.hasLiveFix && loc.lat != null && loc.lng != null) {
            val pt = GeoPoint(loc.lat, loc.lng)
            val prev = lastOsmScanLocation
            if (prev == null || LocationTracker.haversineMeters(prev, pt) >= 250.0) {
                discoverLiveArea(pt)
            }
        }
        if (stNow.navigationState.isNavigating) {
            val (nextNav, needReroute) = liveNavManager.onLocationUpdate(loc)
            _uiState.update { it.copy(navigationState = nextNav) }
            if (needReroute && nextNav.targetZone != null) {
                triggerOffRouteReroute(nextNav.targetZone, activeLocation())
            }
        }
        recomputeAll()
    }

    val compassTracker = CompassTracker(application) { comp ->
        _uiState.update { it.copy(compassTelemetry = comp) }
        updateLiveScannerAndGuidance()
    }

    private val _uiState = MutableStateFlow(ParkarUiState(roadSegments = repository.allRoadSegments()))
    val uiState: StateFlow<ParkarUiState> = _uiState.asStateFlow()

    init {
        checkArSupport()
        viewModelScope.launch {
            val snap = repository.prefsStore?.getSnapshot() ?: StoredPrefs()
            repository.backendBaseUrl = snap.backendUrl
            repository.jwtToken = snap.jwtToken

            withContext(Dispatchers.IO) { repository.loadRoomPersistence() }

            _uiState.update {
                it.copy(
                    prefsLoaded = true,
                    onboardingCompleted = snap.onboardingCompleted,
                    selectedVehicle = snap.selectedVehicle,
                    language = snap.language,
                    userProfile = UserProfile(
                        id = snap.userId,
                        name = snap.userName,
                        email = snap.userEmail,
                        role = snap.userRole,
                        isAuthenticated = snap.jwtToken.isNotBlank(),
                    ),
                    backendUrl = snap.backendUrl,
                    notificationsEnabled = snap.notificationsEnabled,
                    offlineMapsSaved = snap.offlineMapsSaved,
                )
            }
            recomputeAll()

            val online = withContext(Dispatchers.IO) { repository.discoverWorkingBackend() }
            if (online) {
                val loc = activeLocation()
                withContext(Dispatchers.IO) {
                    repository.syncAllFromBackend(loc.lat, loc.lng, snap.selectedVehicle)
                    repository.syncServerRecommendationsAndRoutes(loc, snap.selectedVehicle, _uiState.value.selectedRadiusMeters)
                }
                val aiCfg = withContext(Dispatchers.IO) { aiRepo.fetchCapabilities(repository.backendBaseUrl, verifyAuth = false) }
                _uiState.update {
                    it.copy(
                        aiConfiguration = aiCfg ?: it.aiConfiguration,
                        lastSyncTimestampMs = repository.lastSyncTimestampMs,
                    )
                }
                startLiveWebSocket()
            }
            _uiState.update {
                it.copy(
                    backendUrl = repository.backendBaseUrl,
                    backendOnline = online,
                    isOffline = !repository.isNetworkOnline() && !online,
                )
            }
            recomputeAll(autoFetchBestRoute = true)
        }
    }

    private fun startLiveWebSocket() {
        if (wsStarted) return
        wsStarted = true
        repository.connectWebSocket {
            viewModelScope.launch {
                val loc = activeLocation()
                withContext(Dispatchers.IO) {
                    repository.syncAllFromBackend(loc.lat, loc.lng, _uiState.value.selectedVehicle)
                }
                _uiState.update { it.copy(lastSyncTimestampMs = repository.lastSyncTimestampMs) }
                recomputeAll()
            }
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch { repository.prefsStore?.setOnboardingDone(true) }
        _uiState.update { it.copy(onboardingCompleted = true) }
    }

    fun startTracking(forceRestartLocation: Boolean = false) {
        compassTracker.start()
        locationTracker.startUpdates(forceRestart = forceRestartLocation)
    }

    fun stopTracking() {
        compassTracker.stop()
        locationTracker.stopUpdates()
        liveNavManager.stopNavigation()
        anchorManager.detachAnchor()
        arSessionManager.closeSession()
        repository.closeWebSocket()
    }

    fun onPermissionsHandled() {
        startTracking(forceRestartLocation = true)
        val loc = _uiState.value.locationTelemetry
        if (loc.hasLiveFix && loc.lat != null && loc.lng != null && !_uiState.value.userPinnedDemoMode) {
            discoverLiveArea(GeoPoint(loc.lat, loc.lng))
        }
    }

    fun checkArSupport() {
        val compat = arSessionManager.checkCompatibility()
        val detail = when (compat) {
            ArAvailabilityStatus.SUPPORTED_INSTALLED -> "Google Play Services for AR ready."
            ArAvailabilityStatus.SUPPORTED_NEEDS_INSTALL -> "ARCore supported; install/update Google Play Services for AR."
            ArAvailabilityStatus.UNSUPPORTED_DEVICE -> "ARCore unavailable — Map & Screen-Space Compass active."
            ArAvailabilityStatus.CHECKING -> "Checking ARCore..."
        }
        _uiState.update { it.copy(arStatus = it.arStatus.copy(availability = compat, statusDetail = detail)) }
    }

    fun resumeArSession(activity: Activity) {
        _uiState.update { it.copy(activeCameraOwner = CameraOwner.ARCORE) }
        val status = arSessionManager.resumeSession(activity)
        val placed = if (status.isTrackingGood) {
            val frame = arSessionManager.updateFrame()
            anchorManager.placeForwardGuideAnchor(arSessionManager.getSession(), frame)
        } else false
        _uiState.update {
            it.copy(
                arStatus = status.copy(anchorPlaced = placed),
                activeCameraOwner = if (status.isSessionRunning) CameraOwner.ARCORE else CameraOwner.NONE,
            )
        }
        updateLiveScannerAndGuidance()
    }

    fun activateCameraX() {
        anchorManager.detachAnchor()
        arSessionManager.pauseSession()
        _uiState.update { it.copy(activeCameraOwner = CameraOwner.CAMERAX) }
    }

    fun releaseCameras() {
        anchorManager.detachAnchor()
        arSessionManager.pauseSession()
        _uiState.update { it.copy(activeCameraOwner = CameraOwner.NONE) }
    }

    fun selectVehicle(v: VehicleCategory) {
        lastAutoRouteKey = ""
        _uiState.update { it.copy(selectedVehicle = v, selectedZone = null) }
        viewModelScope.launch {
            repository.prefsStore?.setVehicle(v)
            val loc = activeLocation()
            if (repository.backendConnected) {
                withContext(Dispatchers.IO) {
                    repository.syncServerRecommendationsAndRoutes(loc, v, _uiState.value.selectedRadiusMeters)
                }
            }
            recomputeAll(autoFetchBestRoute = true)
        }
    }

    fun selectRadiusMeters(radiusMeters: Int) {
        lastAutoRouteKey = ""
        _uiState.update { it.copy(selectedRadiusMeters = radiusMeters) }
        viewModelScope.launch {
            if (repository.backendConnected) {
                withContext(Dispatchers.IO) {
                    repository.syncServerRecommendationsAndRoutes(activeLocation(), _uiState.value.selectedVehicle, radiusMeters)
                }
            }
            recomputeAll(autoFetchBestRoute = true)
        }
    }

    fun selectLanguage(lang: AppLanguage) {
        _uiState.update { it.copy(language = lang) }
        viewModelScope.launch { repository.prefsStore?.setLanguage(lang) }
    }

    fun selectCorridor(corr: String) {
        lastAutoRouteKey = ""
        val demoPt = when (corr) {
            "Sitabuldi" -> GeoPoint(21.1424, 79.0796)
            "Dharampeth" -> GeoPoint(21.1391, 79.0610)
            "Sadar" -> GeoPoint(21.1571, 79.0772)
            else -> null
        }
        val pinDemo = demoPt != null
        _uiState.update {
            it.copy(
                selectedCorridor = corr,
                selectedZone = null,
                useDemoLocation = if (corr == "Live GPS") false else pinDemo,
                userPinnedDemoMode = pinDemo,
                demoLocation = demoPt ?: it.demoLocation,
                activeCityLabel = if (pinDemo) "$corr, Nagpur (DEMO)" else it.activeCityLabel,
            )
        }
        if (corr == "Live GPS") {
            discoverLiveArea(activeLocation())
        }
        recomputeAll(autoFetchBestRoute = true)
    }

    fun setManualLocation(pt: GeoPoint) {
        lastAutoRouteKey = ""
        _uiState.update {
            it.copy(
                userPinnedDemoMode = false,
                useDemoLocation = false,
                selectedCorridor = "All",
                selectedZone = null,
            )
        }
        locationTracker.setManualLocation(pt)
        discoverLiveArea(pt)
        setBanner("Pinned location (${"%.4f".format(pt.lat)}, ${"%.4f".format(pt.lng)}).")
    }

    fun updateSearchAndFilters(query: String? = null, statusFilter: String? = null, maxDistMeters: Int? = -1) {
        _uiState.update {
            it.copy(
                searchQuery = query ?: it.searchQuery,
                mapStatusFilter = statusFilter ?: it.mapStatusFilter,
                mapMaxDistanceMeters = if (maxDistMeters == -1) it.mapMaxDistanceMeters else maxDistMeters,
            )
        }
        recomputeAll()
    }

    fun activeLocation(): GeoPoint {
        val st = _uiState.value
        val l = st.locationTelemetry
        return if (!st.useDemoLocation && l.lat != null && l.lng != null) {
            GeoPoint(l.lat, l.lng)
        } else {
            st.demoLocation
        }
    }

    fun discoverLiveArea(pt: GeoPoint = activeLocation()) {
        if (_uiState.value.isDiscoveringOsm) return
        lastOsmScanLocation = pt
        _uiState.update { it.copy(isDiscoveringOsm = true) }
        viewModelScope.launch {
            val locality = withContext(Dispatchers.IO) { repository.discoverLiveOsmStreets(pt.lat, pt.lng) }
            _uiState.update {
                it.copy(
                    isDiscoveringOsm = false,
                    activeCityLabel = locality ?: it.activeCityLabel,
                    lastSyncTimestampMs = repository.lastSyncTimestampMs,
                )
            }
            recomputeAll(autoFetchBestRoute = true)
        }
    }

    fun selectZone(zone: ParkingZone) {
        val rec = _uiState.value.recommendations.firstOrNull { it.zone.id == zone.id }
        _uiState.update {
            it.copy(
                selectedZone = zone,
                selectedRecommendation = rec,
                routeWaypoints = rec?.routeWaypoints ?: listOf(activeLocation(), zone.location),
            )
        }
        updateLiveScannerAndGuidance()
        loadRouteForZone(zone)
        loadPredictionForZone(zone.id)
    }

    fun loadRouteForZone(zone: ParkingZone? = _uiState.value.selectedZone) {
        val z = zone ?: return
        val from = activeLocation()
        val ent = repository.getEntrances().firstOrNull { it.id == z.entranceId }
        val to = ent?.location ?: z.location
        val veh = _uiState.value.selectedVehicle
        viewModelScope.launch {
            val route = withContext(Dispatchers.IO) { repository.fetchRouteToZone(z.id, from, to, veh) }
            _uiState.update {
                it.copy(
                    routeWaypoints = route.waypoints,
                    routeDistanceMeters = route.distanceMeters,
                    routeEtaMinutes = route.estimatedMinutes,
                    routeSteps = route.steps,
                    turnInstruction = route.turnInstruction,
                    routingAvailable = route.routingAvailable,
                    isStraightLineApprox = route.isStraightLineApprox,
                    routeModeNotice = route.modeNotice,
                )
            }
            recomputeAll(autoFetchBestRoute = false)
        }
    }

    fun startActiveNavigation(zone: ParkingZone? = _uiState.value.selectedZone ?: _uiState.value.discoveryOutcome.bestRecommendation?.zone) {
        val z = zone ?: run {
            setBanner("No suitable verified parking selected for navigation.")
            return
        }
        selectZone(z)
        locationTracker.setTrackingMode(LocationTrackingMode.ACTIVE_NAVIGATION)
        val from = activeLocation()
        val ent = repository.getEntrances().firstOrNull { it.id == z.entranceId }
        val dest = ent?.location ?: z.location
        val veh = _uiState.value.selectedVehicle

        viewModelScope.launch {
            val route = withContext(Dispatchers.IO) { repository.fetchRouteToZone(z.id, from, dest, veh) }
            val navState = liveNavManager.startNavigation(z, dest, route, _uiState.value.locationTelemetry)
            _uiState.update {
                it.copy(
                    selectedZone = z,
                    navigationState = navState,
                    routeWaypoints = route.waypoints,
                    routeDistanceMeters = route.distanceMeters,
                    routeEtaMinutes = route.estimatedMinutes,
                    routeSteps = route.steps,
                    turnInstruction = route.turnInstruction,
                    routingAvailable = route.routingAvailable,
                    isStraightLineApprox = route.isStraightLineApprox,
                    routeModeNotice = route.modeNotice,
                )
            }
        }
    }

    fun stopActiveNavigation() {
        val stopped = liveNavManager.stopNavigation()
        locationTracker.setTrackingMode(LocationTrackingMode.BALANCED_IDLE)
        _uiState.update { it.copy(navigationState = stopped) }
    }

    private fun triggerOffRouteReroute(zone: ParkingZone, from: GeoPoint) {
        val ent = repository.getEntrances().firstOrNull { it.id == zone.entranceId }
        val dest = ent?.location ?: zone.location
        val veh = _uiState.value.selectedVehicle
        viewModelScope.launch {
            val freshRoute = withContext(Dispatchers.IO) { repository.fetchRouteToZone(zone.id, from, dest, veh) }
            val nextNav = liveNavManager.updateRouteAfterReroute(freshRoute)
            _uiState.update {
                it.copy(
                    navigationState = nextNav,
                    routeWaypoints = freshRoute.waypoints,
                    routeDistanceMeters = freshRoute.distanceMeters,
                    routeEtaMinutes = freshRoute.estimatedMinutes,
                    routeSteps = freshRoute.steps,
                    turnInstruction = freshRoute.turnInstruction,
                    routingAvailable = freshRoute.routingAvailable,
                    isStraightLineApprox = freshRoute.isStraightLineApprox,
                )
            }
        }
    }

    fun loadPredictionForZone(zoneId: String) {
        viewModelScope.launch {
            val pred = withContext(Dispatchers.IO) { aiRepo.fetchPrediction(repository.backendBaseUrl, zoneId, arrivalMinutes = 10) }
            _uiState.update { it.copy(activePrediction = pred) }
        }
    }

    fun submitReport(
        reporterType: String,
        zoneId: String,
        kind: ReportKind,
        spaces: Int?,
        note: String,
        photoFile: File? = null,
    ) {
        viewModelScope.launch {
            val uid = _uiState.value.userProfile.id
            val (_, msg) = withContext(Dispatchers.IO) {
                repository.submitCommunityReport(
                    reporterId = if (reporterType == "SHOPKEEPER") "shop_$uid" else uid,
                    reporterType = reporterType,
                    zoneId = zoneId,
                    reportKind = kind,
                    vehicle = _uiState.value.selectedVehicle,
                    availableSpaces = spaces,
                    note = note,
                    photoFile = photoFile,
                )
            }
            recomputeAll()
            setBanner(msg)
        }
    }

    fun confirmExistingReport(reportId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repository.confirmExistingReport(reportId) }
            recomputeAll()
            setBanner("Confirmed report freshness.")
        }
    }

    fun parkHere(zoneId: String, searchTimeMins: Double? = null) {
        stopActiveNavigation()
        viewModelScope.launch {
            val (sess, msg) = withContext(Dispatchers.IO) {
                repository.confirmParkedSession(zoneId, _uiState.value.selectedVehicle, searchTimeMins)
            }
            recomputeAll()
            setBanner(msg)
            if (sess != null) {
                _uiState.update { it.copy(activeSession = sess) }
            }
        }
    }

    fun leaveParking() {
        viewModelScope.launch {
            val (_, msg) = withContext(Dispatchers.IO) { repository.leaveActiveSession() }
            recomputeAll()
            _uiState.update { it.copy(activeSession = null) }
            setBanner(msg)
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            val (_, msg) = withContext(Dispatchers.IO) { repository.deleteHistoryItem(sessionId) }
            recomputeAll()
            setBanner(msg)
        }
    }

    fun login(email: String, pw: String) {
        viewModelScope.launch {
            val (ok, msg) = withContext(Dispatchers.IO) { repository.login(email, pw) }
            if (ok) {
                val snap = repository.prefsStore?.getSnapshot()
                if (snap != null) {
                    _uiState.update {
                        it.copy(
                            userProfile = UserProfile(snap.userId, snap.userName, snap.userEmail, snap.userRole, true),
                            backendOnline = true,
                        )
                    }
                }
                withContext(Dispatchers.IO) {
                    val loc = activeLocation()
                    repository.syncAllFromBackend(loc.lat, loc.lng, _uiState.value.selectedVehicle)
                }
                recomputeAll(autoFetchBestRoute = true)
            }
            setBanner(msg)
        }
    }

    fun register(name: String, email: String, pw: String, role: String) {
        viewModelScope.launch {
            val (ok, msg) = withContext(Dispatchers.IO) {
                repository.register(name, email, pw, role, _uiState.value.selectedVehicle)
            }
            if (ok) {
                val snap = repository.prefsStore?.getSnapshot()
                if (snap != null) {
                    _uiState.update {
                        it.copy(userProfile = UserProfile(snap.userId, snap.userName, snap.userEmail, snap.userRole, true))
                    }
                }
            }
            setBanner(msg)
        }
    }

    fun updateProfile(name: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repository.updateProfileRemoteAndLocal(name, _uiState.value.selectedVehicle, _uiState.value.language.code)
            }
            _uiState.update { it.copy(userProfile = it.userProfile.copy(name = name)) }
            setBanner("Profile updated.")
        }
    }

    fun logout() {
        viewModelScope.launch {
            repository.jwtToken = ""
            repository.prefsStore?.clearAuth()
            _uiState.update {
                it.copy(userProfile = UserProfile(id = "local_driver", name = "Guest Driver", email = "guest@parkar.local", role = "DRIVER", isAuthenticated = false))
            }
            setBanner("Logged out cleanly.")
        }
    }

    fun toggleNotifications(enabled: Boolean) {
        _uiState.update { it.copy(notificationsEnabled = enabled) }
        viewModelScope.launch { repository.prefsStore?.setNotificationsEnabled(enabled) }
    }

    fun downloadOfflineCache() {
        viewModelScope.launch {
            val cnt = withContext(Dispatchers.IO) { repository.persistZonesToRoom() }
            _uiState.update { it.copy(offlineMapsSaved = cnt > 0, lastSyncTimestampMs = System.currentTimeMillis()) }
            setBanner("Saved $cnt parking zones & rules offline in Room DB.")
        }
    }

    fun clearLocalPrivacyData() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repository.clearPersonalLocalData() }
            recomputeAll()
            setBanner("Personal history & queued local reports cleared.")
        }
    }

    fun updateBackendUrl(url: String) {
        repository.backendBaseUrl = url.trim()
        viewModelScope.launch {
            repository.prefsStore?.setBackendUrl(url.trim())
            val ok = withContext(Dispatchers.IO) { repository.discoverWorkingBackend() }
            if (ok) {
                val loc = activeLocation()
                withContext(Dispatchers.IO) { repository.syncAllFromBackend(loc.lat, loc.lng, _uiState.value.selectedVehicle) }
                val aiCfg = withContext(Dispatchers.IO) { aiRepo.fetchCapabilities(repository.backendBaseUrl, verifyAuth = true) }
                if (aiCfg != null) {
                    _uiState.update { it.copy(aiConfiguration = aiCfg) }
                }
                startLiveWebSocket()
            }
            _uiState.update {
                it.copy(
                    backendUrl = repository.backendBaseUrl,
                    backendOnline = ok,
                    isOffline = !repository.isNetworkOnline() && !ok,
                    lastSyncTimestampMs = repository.lastSyncTimestampMs,
                )
            }
            recomputeAll(autoFetchBestRoute = true)
            setBanner(if (ok) "Connected to ${repository.backendBaseUrl}" else "Offline mode — using local Room cache.")
        }
    }

    fun refreshImpactData() {
        viewModelScope.launch {
            if (repository.discoverWorkingBackend()) {
                val loc = activeLocation()
                withContext(Dispatchers.IO) { repository.syncAllFromBackend(loc.lat, loc.lng, _uiState.value.selectedVehicle) }
                _uiState.update { it.copy(lastSyncTimestampMs = repository.lastSyncTimestampMs) }
            }
            recomputeAll()
        }
    }

    fun calibrateCompass() {
        compassTracker.requestCalibration()
        setBanner("Move device in a figure-8 motion to calibrate compass.")
    }

    fun setBanner(msg: String) {
        _uiState.update { it.copy(bannerMessage = msg) }
    }

    fun clearBanner() {
        _uiState.update { it.copy(bannerMessage = "") }
    }

    private fun updateLiveScannerAndGuidance() {
        val st = _uiState.value
        val loc = activeLocation()
        val sc = repository.scanCandidatesByBearing(loc, st.compassTelemetry.azimuthDeg, st.selectedVehicle)
        val targetZone = st.selectedZone ?: st.discoveryOutcome.bestRecommendation?.zone ?: sc.firstOrNull()?.zone
        val targetEnt = targetZone?.let { z -> repository.getEntrances().firstOrNull { it.id == z.entranceId } }
        val g = if (targetEnt != null) {
            arNavEngine.computeGuidance(loc, st.compassTelemetry.azimuthDeg, targetEnt.location)
        } else null
        val fb = arFallbackManager.evaluate(st.arStatus, st.locationTelemetry, st.compassTelemetry)
        _uiState.update {
            it.copy(
                scannerCandidates = sc,
                guidance = g,
                fallbackDecision = fb,
            )
        }
    }

    private fun recomputeAll(autoFetchBestRoute: Boolean = false) {
        val st = _uiState.value
        val loc = activeLocation()
        val discovery = repository.discoverBestParking(
            userLocation = loc,
            vehicle = st.selectedVehicle,
            maxRadiusMeters = st.selectedRadiusMeters,
            corridorFilter = st.selectedCorridor,
            searchQuery = st.searchQuery,
        )
        val recs = repository.recommendZones(loc, st.selectedVehicle, st.selectedCorridor, st.searchQuery, st.mapMaxDistanceMeters)
        val zonesAll = repository.getAllZones()
        val bestZone = discovery.bestRecommendation?.zone
        val curZone = st.selectedZone?.let { prev -> zonesAll.firstOrNull { it.id == prev.id } } ?: bestZone ?: recs.firstOrNull()?.zone
        val curRec = discovery.bestRecommendation?.takeIf { it.zone.id == curZone?.id }
            ?: recs.firstOrNull { it.zone.id == curZone?.id }
            ?: discovery.bestRecommendation

        val sessions = repository.getSessions()
        val activeSess = sessions.firstOrNull { it.status == "ACTIVE" }

        _uiState.update {
            it.copy(
                roadSegments = repository.allRoadSegments(),
                zones = zonesAll,
                communityReports = repository.getCommunityFeed(),
                sessions = sessions,
                activeSession = activeSess,
                discoveryOutcome = discovery,
                recommendations = recs,
                selectedZone = curZone,
                selectedRecommendation = curRec,
                impactStats = repository.computeImpactStats(st.useDemoLocation),
                isOffline = !repository.isNetworkOnline() && !repository.backendConnected,
            )
        }
        updateLiveScannerAndGuidance()

        if (autoFetchBestRoute && curZone != null) {
            val routeKey = "${curZone.id}:${st.selectedVehicle.name}:${"%.3f".format(loc.lat)}:${"%.3f".format(loc.lng)}"
            if (routeKey != lastAutoRouteKey) {
                lastAutoRouteKey = routeKey
                loadRouteForZone(curZone)
                loadPredictionForZone(curZone.id)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopTracking()
    }
}
