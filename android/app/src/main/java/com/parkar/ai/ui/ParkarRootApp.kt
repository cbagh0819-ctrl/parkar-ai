package com.parkar.ai.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.parkar.ai.ui.screens.ActivityHubScreen
import com.parkar.ai.ui.screens.AiVisionAndSignScreen
import com.parkar.ai.ui.screens.ArNavigationScreen
import com.parkar.ai.ui.screens.ArStreetScannerScreen
import com.parkar.ai.ui.screens.CityImpactScreen
import com.parkar.ai.ui.screens.CommunityUpdatesScreen
import com.parkar.ai.ui.screens.HomeDashboardScreen
import com.parkar.ai.ui.screens.OnboardingScreen
import com.parkar.ai.ui.screens.ParkingConfirmationScreen
import com.parkar.ai.ui.screens.ParkingHistoryScreen
import com.parkar.ai.ui.screens.ParkingResultScreen
import com.parkar.ai.ui.screens.PermissionsScreen
import com.parkar.ai.ui.screens.ProfileSettingsScreen
import com.parkar.ai.ui.screens.ShopkeeperModeScreen
import com.parkar.ai.ui.screens.SideLaneDiscoveryMapScreen
import com.parkar.ai.ui.screens.SplashScreen
import com.parkar.ai.ui.screens.VehicleSelectionScreen
import com.parkar.ai.ui.theme.ParkarColors
import com.parkar.ai.ui.theme.stringsFor
import com.parkar.ai.ui.viewmodel.AIAnalysisViewModel
import com.parkar.ai.ui.viewmodel.ParkarViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

object ParkarRoutes {
    const val SPLASH = "splash"
    const val ONBOARDING = "onboarding"
    const val PERMISSIONS = "permissions"
    const val HOME = "home"
    const val MAP = "map"
    const val AR_NAV = "ar_nav"
    const val ACTIVITY = "activity"
    const val PROFILE = "profile"
    const val VEHICLE = "vehicle"
    const val SCANNER = "scanner"
    const val AI_VISION = "ai_vision"
    const val RESULT = "result"
    const val COMMUNITY = "community"
    const val SHOPKEEPER = "shopkeeper"
    const val CONFIRM = "confirm"
    const val HISTORY = "history"
    const val IMPACT = "impact"
}

@Composable
fun ParkarRootApp(
    vm: ParkarViewModel = viewModel(),
    aiVm: AIAnalysisViewModel = viewModel(),
) {
    val state by vm.uiState.collectAsState()
    val aiState by aiVm.state.collectAsState()
    val s = remember(state.language) { stringsFor(state.language) }
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: ParkarRoutes.SPLASH
    val context = LocalContext.current

    LaunchedEffect(state.backendOnline, state.backendUrl) {
        if (state.backendOnline) {
            aiVm.refreshCapabilities(state.backendUrl, verifyAuth = false)
        }
    }

    LaunchedEffect(state.bannerMessage) {
        if (state.bannerMessage.isNotBlank()) {
            delay(3600)
            vm.clearBanner()
        }
    }

    val colorScheme = darkColorScheme(
        primary = ParkarColors.AccentGreen,
        onPrimary = ParkarColors.BgPrimary,
        background = ParkarColors.BgPrimary,
        surface = ParkarColors.CardBg,
        onBackground = ParkarColors.TextPrimary,
        onSurface = ParkarColors.TextPrimary,
    )

    val showBottomBar = currentRoute !in setOf(
        ParkarRoutes.SPLASH,
        ParkarRoutes.ONBOARDING,
        ParkarRoutes.PERMISSIONS,
        ParkarRoutes.SCANNER,
        ParkarRoutes.AI_VISION,
    )

    MaterialTheme(colorScheme = colorScheme) {
        Scaffold(
            containerColor = ParkarColors.BgPrimary,
            topBar = {
                if (currentRoute !in setOf(ParkarRoutes.SPLASH, ParkarRoutes.ONBOARDING)) {
                    Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
                        if (state.isOffline) {
                            val syncTxt = state.lastSyncTimestampMs?.let {
                                "Last sync ${SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(it))}"
                            } ?: "Using local Room cache"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(ParkarColors.AccentYellow.copy(alpha = 0.22f))
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(Icons.Filled.CloudOff, null, tint = ParkarColors.AccentYellow, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "OFFLINE • $syncTxt • Live availability paused",
                                    color = ParkarColors.AccentYellow,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        if (state.bannerMessage.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(ParkarColors.NavigationBlue)
                                    .clickable { vm.clearBanner() }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                            ) {
                                Text(state.bannerMessage, color = ParkarColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            },
            bottomBar = {
                if (showBottomBar) {
                    ParkarBottomBar(
                        currentRoute = currentRoute,
                        s = s,
                        onNavigate = { target ->
                            navController.navigate(target) {
                                popUpTo(ParkarRoutes.HOME) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                    )
                }
            },
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = ParkarRoutes.SPLASH,
                modifier = Modifier.fillMaxSize().padding(innerPadding),
            ) {
                composable(ParkarRoutes.SPLASH) {
                    SplashScreen(
                        prefsLoaded = state.prefsLoaded,
                        onboardingCompleted = state.onboardingCompleted,
                        s = s,
                        onDone = { alreadyOnboarded ->
                            val hasLoc = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            val nextRoute = when {
                                !alreadyOnboarded -> ParkarRoutes.ONBOARDING
                                !hasLoc -> ParkarRoutes.PERMISSIONS
                                else -> {
                                    vm.startTracking()
                                    ParkarRoutes.HOME
                                }
                            }
                            navController.navigate(nextRoute) { popUpTo(ParkarRoutes.SPLASH) { inclusive = true } }
                        },
                    )
                }

                composable(ParkarRoutes.ONBOARDING) {
                    OnboardingScreen(
                        s = s,
                        onFinish = {
                            vm.completeOnboarding()
                            navController.navigate(ParkarRoutes.PERMISSIONS) { popUpTo(ParkarRoutes.ONBOARDING) { inclusive = true } }
                        },
                    )
                }

                composable(ParkarRoutes.PERMISSIONS) {
                    PermissionsScreen(
                        state = state,
                        s = s,
                        onPermissionsHandled = {
                            vm.onPermissionsHandled()
                            navController.navigate(ParkarRoutes.HOME) { popUpTo(ParkarRoutes.PERMISSIONS) { inclusive = true } }
                        },
                        onContinueMapFallback = {
                            vm.startTracking()
                            navController.navigate(ParkarRoutes.HOME) { popUpTo(ParkarRoutes.PERMISSIONS) { inclusive = true } }
                        },
                    )
                }

                composable(ParkarRoutes.HOME) {
                    HomeDashboardScreen(
                        state = state,
                        s = s,
                        rulesEngine = vm.repository.rulesEngine,
                        availabilityEngine = vm.repository.availabilityEngine,
                        onSelectLanguage = vm::selectLanguage,
                        onSelectVehicle = vm::selectVehicle,
                        onSelectRadius = vm::selectRadiusMeters,
                        onSelectZone = vm::selectZone,
                        onManualLocationPicked = vm::setManualLocation,
                        onOpenSearchMap = { navController.navigate(ParkarRoutes.MAP) },
                        onStartNavigation = { z ->
                            vm.startActiveNavigation(z)
                            navController.navigate(ParkarRoutes.AR_NAV)
                        },
                        onOpenResult = { z ->
                            vm.selectZone(z)
                            navController.navigate(ParkarRoutes.RESULT)
                        },
                        onOpenAiScanner = { navController.navigate(ParkarRoutes.AI_VISION) },
                        onLeaveParking = vm::leaveParking,
                    )
                }

                composable(ParkarRoutes.MAP) {
                    SideLaneDiscoveryMapScreen(
                        state = state,
                        s = s,
                        rulesEngine = vm.repository.rulesEngine,
                        availabilityEngine = vm.repository.availabilityEngine,
                        onSearchChange = { q -> vm.updateSearchAndFilters(query = q) },
                        onStatusFilterChange = { f -> vm.updateSearchAndFilters(statusFilter = f) },
                        onDistanceFilterChange = { d -> vm.updateSearchAndFilters(maxDistMeters = d) },
                        onCorridorSelect = vm::selectCorridor,
                        onDiscoverLiveOsm = { vm.discoverLiveArea(vm.activeLocation()) },
                        onSelectZone = vm::selectZone,
                        onManualLocationPicked = vm::setManualLocation,
                        onOpenResult = { navController.navigate(ParkarRoutes.RESULT) },
                        onStartNavigate = {
                            vm.startActiveNavigation()
                            navController.navigate(ParkarRoutes.AR_NAV)
                        },
                        onConfirmPark = { navController.navigate(ParkarRoutes.CONFIRM) },
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(ParkarRoutes.AR_NAV) {
                    ArNavigationScreen(
                        state = state,
                        s = s,
                        rulesEngine = vm.repository.rulesEngine,
                        availabilityEngine = vm.repository.availabilityEngine,
                        arSession = vm.arSessionManager.getSession(),
                        onResumeAr = vm::resumeArSession,
                        onActivateCameraX = vm::activateCameraX,
                        onReleaseCameras = vm::releaseCameras,
                        onStartNav = { vm.startActiveNavigation() },
                        onEndNav = {
                            vm.stopActiveNavigation()
                            navController.navigate(ParkarRoutes.HOME) { popUpTo(ParkarRoutes.HOME) { inclusive = true } }
                        },
                        onConfirmArrivalPark = { navController.navigate(ParkarRoutes.CONFIRM) },
                        onSelectZone = vm::selectZone,
                        onManualLocationPicked = vm::setManualLocation,
                    )
                }

                composable(ParkarRoutes.ACTIVITY) {
                    ActivityHubScreen(
                        state = state,
                        s = s,
                        onOpenAiVision = { navController.navigate(ParkarRoutes.AI_VISION) },
                        onOpenArScanner = { navController.navigate(ParkarRoutes.SCANNER) },
                        onOpenCommunity = { navController.navigate(ParkarRoutes.COMMUNITY) },
                        onOpenShopkeeper = { navController.navigate(ParkarRoutes.SHOPKEEPER) },
                        onOpenConfirmPark = { navController.navigate(ParkarRoutes.CONFIRM) },
                        onOpenHistory = { navController.navigate(ParkarRoutes.HISTORY) },
                    )
                }

                composable(ParkarRoutes.VEHICLE) {
                    VehicleSelectionScreen(
                        selectedVehicle = state.selectedVehicle,
                        language = state.language,
                        s = s,
                        onSelect = vm::selectVehicle,
                        onBackOrContinue = { navController.popBackStack() },
                    )
                }

                composable(ParkarRoutes.SCANNER) {
                    ArStreetScannerScreen(
                        state = state,
                        s = s,
                        arSession = vm.arSessionManager.getSession(),
                        onResumeAr = vm::resumeArSession,
                        onActivateCameraX = vm::activateCameraX,
                        onReleaseCameras = vm::releaseCameras,
                        onCalibrateCompass = vm::calibrateCompass,
                        onSelectCandidate = { zone ->
                            vm.selectZone(zone)
                            navController.navigate(ParkarRoutes.RESULT)
                        },
                        onOpenAiVision = { navController.navigate(ParkarRoutes.AI_VISION) },
                        onSwitchToMap = { navController.navigate(ParkarRoutes.MAP) },
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(ParkarRoutes.AI_VISION) {
                    AiVisionAndSignScreen(
                        state = state,
                        aiState = aiState,
                        s = s,
                        onActivateCameraX = vm::activateCameraX,
                        onReleaseCameras = vm::releaseCameras,
                        onAnalyzeScene = { file, zId, consent ->
                            aiVm.analyzeStreetScene(state.backendUrl, vm.repository.jwtToken, file, zId, consent)
                        },
                        onAnalyzeSign = { file, zId, consent ->
                            aiVm.analyzeParkingSign(state.backendUrl, vm.repository.jwtToken, file, zId, consent)
                        },
                        onDeleteObservation = { obsId, isScene ->
                            aiVm.deleteObservationEvidence(state.backendUrl, vm.repository.jwtToken, obsId, isScene)
                        },
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(ParkarRoutes.RESULT) {
                    ParkingResultScreen(
                        state = state,
                        s = s,
                        rulesEngine = vm.repository.rulesEngine,
                        availabilityEngine = vm.repository.availabilityEngine,
                        onRefreshPrediction = vm::loadPredictionForZone,
                        onNavigateLive = {
                            vm.startActiveNavigation()
                            navController.navigate(ParkarRoutes.AR_NAV)
                        },
                        onViewMap = { navController.navigate(ParkarRoutes.MAP) },
                        onConfirmPark = { navController.navigate(ParkarRoutes.CONFIRM) },
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(ParkarRoutes.COMMUNITY) {
                    CommunityUpdatesScreen(
                        state = state,
                        s = s,
                        onSubmitDriverReport = { zId, kind, spaces, note -> vm.submitReport("DRIVER", zId, kind, spaces, note) },
                        onConfirmReport = vm::confirmExistingReport,
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(ParkarRoutes.SHOPKEEPER) {
                    ShopkeeperModeScreen(
                        state = state,
                        s = s,
                        onActivateCameraX = vm::activateCameraX,
                        onReleaseCameras = vm::releaseCameras,
                        onSubmitShopkeeper = { zId, kind, spaces, note, photoFile ->
                            vm.submitReport("SHOPKEEPER", zId, kind, spaces, note, photoFile)
                        },
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(ParkarRoutes.CONFIRM) {
                    ParkingConfirmationScreen(
                        state = state,
                        s = s,
                        rulesEngine = vm.repository.rulesEngine,
                        onSelectZone = vm::selectZone,
                        onConfirmParked = { zId, searchMins ->
                            vm.parkHere(zId, searchMins)
                            navController.navigate(ParkarRoutes.HISTORY)
                        },
                        onConfirmLeft = {
                            vm.leaveParking()
                            navController.navigate(ParkarRoutes.HOME)
                        },
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(ParkarRoutes.HISTORY) {
                    ParkingHistoryScreen(
                        state = state,
                        s = s,
                        onDeleteSession = vm::deleteSession,
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(ParkarRoutes.PROFILE) {
                    ProfileSettingsScreen(
                        state = state,
                        s = s,
                        onLogin = vm::login,
                        onRegister = vm::register,
                        onUpdateProfile = vm::updateProfile,
                        onLogout = vm::logout,
                        onOpenVehicleSelection = { navController.navigate(ParkarRoutes.VEHICLE) },
                        onSelectLanguage = vm::selectLanguage,
                        onToggleNotifications = vm::toggleNotifications,
                        onDownloadOfflineCache = vm::downloadOfflineCache,
                        onClearPrivacyData = vm::clearLocalPrivacyData,
                        onUpdateBackendUrl = vm::updateBackendUrl,
                        onOpenImpactDashboard = { navController.navigate(ParkarRoutes.IMPACT) },
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(ParkarRoutes.IMPACT) {
                    CityImpactScreen(
                        state = state,
                        s = s,
                        onRefresh = vm::refreshImpactData,
                        onOpenMap = { navController.navigate(ParkarRoutes.MAP) },
                        onOpenCommunity = { navController.navigate(ParkarRoutes.COMMUNITY) },
                        onBack = { navController.popBackStack() },
                    )
                }
            }
        }
    }
}

/**
 * Section 5 Exact 5-Tab Bottom Navigation:
 * 1. Home | 2. Map | 3. Navigation | 4. Activity | 5. Profile
 */
@Composable
private fun ParkarBottomBar(
    currentRoute: String,
    s: com.parkar.ai.ui.theme.ParkarStrings,
    onNavigate: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ParkarColors.BgSecondary)
            .navigationBarsPadding()
            .padding(vertical = 8.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BottomTabItem(Icons.Filled.Home, s.navHome, currentRoute == ParkarRoutes.HOME) { onNavigate(ParkarRoutes.HOME) }
        BottomTabItem(Icons.Filled.Map, s.navMap, currentRoute == ParkarRoutes.MAP) { onNavigate(ParkarRoutes.MAP) }

        Box(
            modifier = Modifier
                .size(50.dp)
                .clip(CircleShape)
                .background(ParkarColors.AccentGreen)
                .clickable { onNavigate(ParkarRoutes.AR_NAV) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Navigation, s.navNavigation, tint = ParkarColors.BgPrimary, modifier = Modifier.size(25.dp))
        }

        BottomTabItem(Icons.Filled.History, s.navActivity, currentRoute == ParkarRoutes.ACTIVITY) { onNavigate(ParkarRoutes.ACTIVITY) }
        BottomTabItem(Icons.Filled.Person, s.navProfile, currentRoute == ParkarRoutes.PROFILE) { onNavigate(ParkarRoutes.PROFILE) }
    }
}

@Composable
private fun BottomTabItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (selected) ParkarColors.AccentGreen else ParkarColors.TextSecondary
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(20.dp))
        Text(label, color = tint, fontSize = 10.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}
