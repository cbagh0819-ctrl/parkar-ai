package com.parkar.ai.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.parkar.ai.domain.availability.ParkingAvailabilityEngine
import com.parkar.ai.domain.model.AppLanguage
import com.parkar.ai.domain.model.AvailabilityState
import com.parkar.ai.domain.model.GeoPoint
import com.parkar.ai.domain.model.ParkingZone
import com.parkar.ai.domain.model.VehicleCategory
import com.parkar.ai.location.LocationTracker
import com.parkar.ai.parking.ParkingRulesEngine
import com.parkar.ai.ui.components.ParkarInteractiveMap
import com.parkar.ai.ui.theme.CitySkylineRoadGraphic
import com.parkar.ai.ui.theme.GreenPrimaryButton
import com.parkar.ai.ui.theme.ParkarColors
import com.parkar.ai.ui.theme.ParkarStrings
import com.parkar.ai.ui.theme.StatusChipBadge
import com.parkar.ai.ui.viewmodel.ParkarUiState
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun SplashScreen(
    prefsLoaded: Boolean,
    onboardingCompleted: Boolean,
    s: ParkarStrings,
    onDone: (goHome: Boolean) -> Unit,
) {
    var started by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (started) 1f else 0.84f,
        animationSpec = tween(500),
        label = "splashScale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (started) 1f else 0.2f,
        animationSpec = tween(500),
        label = "splashAlpha",
    )

    LaunchedEffect(Unit) { started = true }
    LaunchedEffect(prefsLoaded, onboardingCompleted) {
        if (prefsLoaded) {
            delay(750)
            onDone(onboardingCompleted)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(ParkarColors.BgPrimary)) {
        CitySkylineRoadGraphic(
            modifier = Modifier.fillMaxWidth().height(220.dp).align(Alignment.BottomCenter),
        )
        Column(
            modifier = Modifier.fillMaxSize().padding(28.dp).scale(scale).alpha(alpha),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier.size(92.dp).clip(RoundedCornerShape(26.dp)).background(ParkarColors.AccentGreen),
                contentAlignment = Alignment.Center,
            ) {
                Text("P", color = ParkarColors.BgPrimary, fontSize = 52.sp, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("PARKAR ", color = ParkarColors.TextPrimary, fontSize = 32.sp, fontWeight = FontWeight.Black)
                Text("AI", color = ParkarColors.AccentGreen, fontSize = 32.sp, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.height(8.dp))
            Text(s.tagline, color = ParkarColors.TextSecondary, fontSize = 15.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun OnboardingScreen(s: ParkarStrings, onFinish: () -> Unit) {
    var slideIndex by remember { mutableIntStateOf(0) }
    val slideIcons = listOf(Icons.Filled.Explore, Icons.Filled.CheckCircle, Icons.Filled.QrCodeScanner)

    Column(
        modifier = Modifier.fillMaxSize().background(ParkarColors.BgPrimary).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text(
                text = s.skip,
                color = ParkarColors.TextSecondary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onFinish() }.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        Spacer(Modifier.weight(1f))
        Box(
            modifier = Modifier.size(126.dp).clip(CircleShape).background(ParkarColors.CardBg).border(2.dp, ParkarColors.AccentGreen.copy(alpha = 0.6f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(slideIcons[slideIndex], null, tint = ParkarColors.AccentGreen, modifier = Modifier.size(58.dp))
        }
        Spacer(Modifier.height(26.dp))
        Text(s.onboardingTitles[slideIndex], color = ParkarColors.TextPrimary, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(s.onboardingBodies[slideIndex], color = ParkarColors.TextSecondary, fontSize = 14.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.weight(1f))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(3) { idx ->
                Box(
                    modifier = Modifier
                        .height(8.dp)
                        .width(if (idx == slideIndex) 28.dp else 8.dp)
                        .clip(CircleShape)
                        .background(if (idx == slideIndex) ParkarColors.AccentGreen else ParkarColors.CardBorder),
                )
            }
        }
        Spacer(Modifier.height(22.dp))
        GreenPrimaryButton(
            text = if (slideIndex < 2) s.next else s.getStarted,
            onClick = { if (slideIndex < 2) slideIndex++ else onFinish() },
        )
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
fun PermissionsScreen(
    state: ParkarUiState,
    s: ParkarStrings,
    onPermissionsHandled: () -> Unit,
    onContinueMapFallback: () -> Unit,
) {
    val context = LocalContext.current
    fun checkGranted(perm: String): Boolean =
        ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED

    var hasCamera by remember { mutableStateOf(checkGranted(Manifest.permission.CAMERA)) }
    var hasFine by remember { mutableStateOf(checkGranted(Manifest.permission.ACCESS_FINE_LOCATION)) }
    var hasCoarse by remember { mutableStateOf(checkGranted(Manifest.permission.ACCESS_COARSE_LOCATION)) }
    var hasNotif by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) checkGranted(Manifest.permission.POST_NOTIFICATIONS) else true
        )
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        hasCamera = res[Manifest.permission.CAMERA] ?: hasCamera
        hasFine = res[Manifest.permission.ACCESS_FINE_LOCATION] ?: hasFine
        hasCoarse = res[Manifest.permission.ACCESS_COARSE_LOCATION] ?: hasCoarse
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasNotif = res[Manifest.permission.POST_NOTIFICATIONS] ?: hasNotif
        }
        onPermissionsHandled()
    }

    val perms = remember {
        buildList {
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()
    }

    Column(
        modifier = Modifier.fillMaxSize().background(ParkarColors.BgPrimary).verticalScroll(rememberScrollState()).padding(24.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Text(s.permissionsTitle, color = ParkarColors.TextPrimary, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(6.dp))
        Text(s.permissionsSubtitle, color = ParkarColors.TextSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(18.dp))

        PermissionCardRow(Icons.Filled.LocationOn, "Precise & Approximate Location", "Auto-discovers legal nearby parking & computes route ETA.", hasFine || hasCoarse)
        Spacer(Modifier.height(10.dp))
        PermissionCardRow(Icons.Filled.CameraAlt, "Camera (AR & AI Vision)", "Powers AR guidance and optional AI parking & sign analysis.", hasCamera)
        Spacer(Modifier.height(10.dp))
        PermissionCardRow(Icons.Filled.Sensors, "Compass & Motion Sensors", "Aligns AR bearing direction and heading arrows.", state.compassTelemetry.sensorAvailable)
        Spacer(Modifier.height(10.dp))
        PermissionCardRow(Icons.Filled.Notifications, "Navigation Notifications", "Ongoing turn-by-turn distance & ETA notification while navigating.", hasNotif)

        Spacer(Modifier.height(22.dp))
        GreenPrimaryButton(text = s.allowContinue, onClick = { launcher.launch(perms) })
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onContinueMapFallback, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(24.dp)) {
            Text(s.mapFallbackContinue, color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PermissionCardRow(icon: ImageVector, title: String, desc: String, granted: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ParkarColors.CardBg)
            .border(1.dp, if (granted) ParkarColors.VerifiedGreen.copy(alpha = 0.5f) else ParkarColors.CardBorder, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(ParkarColors.BgSecondary), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = ParkarColors.AccentGreen)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(desc, color = ParkarColors.TextSecondary, fontSize = 12.sp)
        }
        Icon(Icons.Filled.CheckCircle, null, tint = if (granted) ParkarColors.AccentGreen else ParkarColors.TextSecondary.copy(alpha = 0.3f))
    }
}

/**
 * SECTIONS 5 & 22 — MAP-FIRST GOOGLE MAPS STYLE HOME SCREEN
 * Users immediately see live location + markers + auto-recommended nearest parking route
 * with 1-tap Car/Bike/Cycle switching, radius selector, and clear `Navigate` CTA.
 */
@Composable
fun HomeDashboardScreen(
    state: ParkarUiState,
    s: ParkarStrings,
    rulesEngine: ParkingRulesEngine,
    availabilityEngine: ParkingAvailabilityEngine,
    onSelectLanguage: (AppLanguage) -> Unit,
    onSelectVehicle: (VehicleCategory) -> Unit,
    onSelectRadius: (Int) -> Unit,
    onSelectZone: (ParkingZone) -> Unit,
    onManualLocationPicked: (GeoPoint) -> Unit,
    onOpenSearchMap: () -> Unit,
    onStartNavigation: (ParkingZone?) -> Unit,
    onOpenResult: (ParkingZone) -> Unit,
    onOpenAiScanner: () -> Unit,
    onLeaveParking: () -> Unit,
) {
    var manualPinMode by remember { mutableStateOf(false) }
    var sheetExpanded by remember { mutableStateOf(false) }

    val activeLoc = remember(state.useDemoLocation, state.demoLocation, state.locationTelemetry) {
        val l = state.locationTelemetry
        if (!state.useDemoLocation && l.lat != null && l.lng != null) GeoPoint(l.lat, l.lng) else state.demoLocation
    }

    val bestRec = state.discoveryOutcome.bestRecommendation
    val displayedZone = state.selectedZone ?: bestRec?.zone
    val radiusZones = remember(state.zones, activeLoc, state.selectedRadiusMeters) {
        state.zones.filter { LocationTracker.haversineMeters(activeLoc, it.location) <= state.selectedRadiusMeters }
    }

    Box(modifier = Modifier.fillMaxSize().background(ParkarColors.BgPrimary)) {
        // 1. Interactive full-screen Google Maps / MapLibre / Vector Canvas
        ParkarInteractiveMap(
            modifier = Modifier.fillMaxSize(),
            userLocation = activeLoc,
            zones = radiusZones.ifEmpty { state.zones },
            selectedZoneId = displayedZone?.id,
            routeWaypoints = state.routeWaypoints,
            roadSegments = state.roadSegments,
            selectedVehicle = state.selectedVehicle,
            reports = state.communityReports,
            rulesEngine = rulesEngine,
            availabilityEngine = availabilityEngine,
            isOffline = state.isOffline,
            hasLocationPermission = state.locationTelemetry.hasFinePermission || state.locationTelemetry.hasCoarsePermission,
            manualPinMode = manualPinMode,
            topBadgeOffset = 122.dp,
            onToggleManualPinMode = { manualPinMode = !manualPinMode },
            onSelectZone = onSelectZone,
            onManualLocationPicked = {
                manualPinMode = false
                onManualLocationPicked(it)
            },
        )

        // 2. Floating Top Bar: Logo + Location + Search + Language + Vehicle + Radius Pills
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(ParkarColors.BgPrimary.copy(alpha = 0.92f))
                    .border(1.dp, ParkarColors.CardBorder, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(ParkarColors.AccentGreen),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("P", color = ParkarColors.BgPrimary, fontWeight = FontWeight.Black, fontSize = 16.sp)
                }
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(state.activeCityLabel, color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val gpsLine = when {
                        state.locationTelemetry.isManualLocation -> "Manual Pin Location • Tap Map for filters"
                        state.locationTelemetry.accuracyMeters != null -> "Live GPS ±${state.locationTelemetry.accuracyMeters!!.toInt()}m • ${radiusZones.size} zones nearby"
                        state.useDemoLocation -> "Nagpur Pilot Demo • ${radiusZones.size} zones"
                        else -> "Acquiring GPS... (${radiusZones.size} mapped)"
                    }
                    Text(
                        text = gpsLine,
                        color = if (!state.locationTelemetry.isAccuracyGoodForNav) ParkarColors.AccentYellow else ParkarColors.TextSecondary,
                        fontSize = 10.sp,
                        maxLines = 1,
                    )
                }

                // Compact EN/HI/MR toggle
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    AppLanguage.entries.forEach { lang ->
                        val sel = state.language == lang
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (sel) ParkarColors.AccentGreen else ParkarColors.CardBg)
                                .clickable { onSelectLanguage(lang) }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = lang.code,
                                color = if (sel) ParkarColors.BgPrimary else ParkarColors.TextSecondary,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                Spacer(Modifier.width(4.dp))
                IconButton(onClick = onOpenSearchMap, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Search, "Search Parking", tint = ParkarColors.AccentGreen)
                }
            }

            // Vehicle quick selector (Car / Bike / Cycle) + Radius chips
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                VehicleCategory.entries.forEach { cat ->
                    val sel = state.selectedVehicle == cat
                    val lbl = when (state.language) {
                        AppLanguage.EN -> cat.shortChipEn
                        AppLanguage.HI -> cat.labelHi
                        AppLanguage.MR -> cat.labelMr
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (sel) ParkarColors.AccentGreen else ParkarColors.BgPrimary.copy(alpha = 0.90f))
                            .border(1.dp, if (sel) ParkarColors.AccentGreen else ParkarColors.CardBorder, RoundedCornerShape(20.dp))
                            .clickable { onSelectVehicle(cat) }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(vehicleIconFor(cat), null, tint = if (sel) ParkarColors.BgPrimary else ParkarColors.TextPrimary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(lbl, color = if (sel) ParkarColors.BgPrimary else ParkarColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Distance radius pills (500m .. 10km)
                listOf(500 to "500m", 1000 to "1km", 2000 to "2km", 5000 to "5km", 10000 to "10km").forEach { (rMeters, rLbl) ->
                    val sel = state.selectedRadiusMeters == rMeters
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (sel) ParkarColors.NavigationBlue else ParkarColors.BgPrimary.copy(alpha = 0.88f))
                            .border(1.dp, if (sel) ParkarColors.NavigationBlue else ParkarColors.CardBorder, RoundedCornerShape(20.dp))
                            .clickable { onSelectRadius(rMeters) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(rLbl, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // 3. Bottom Expandable Recommendation Sheet + Active Session Bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.activeSession?.let { activeSess ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ParkarColors.CardBg.copy(alpha = 0.96f))
                        .border(1.5.dp, ParkarColors.VerifiedGreen, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Parked at ${activeSess.zoneName}", color = ParkarColors.VerifiedGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text("Tap '${s.iLeft}' when exiting bay", color = ParkarColors.TextSecondary, fontSize = 10.sp)
                    }
                    Button(
                        onClick = onLeaveParking,
                        colors = ButtonDefaults.buttonColors(containerColor = ParkarColors.RestrictedRed, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Text(s.iLeft, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(ParkarColors.CardBg.copy(alpha = 0.97f))
                    .border(1.dp, ParkarColors.CardBorder, RoundedCornerShape(22.dp))
                    .padding(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { sheetExpanded = !sheetExpanded },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusChipBadge(
                            label = if (bestRec != null) "BEST VERIFIED (${state.selectedVehicle.shortChipEn.uppercase()})" else "NO VERIFIED MATCH",
                            color = if (bestRec != null) ParkarColors.VerifiedGreen else ParkarColors.AccentYellow,
                        )
                        Text(
                            text = "${state.discoveryOutcome.alternatives.size + if (bestRec != null) 1 else 0} verified • ${state.discoveryOutcome.unverifiedAlternatives.size} unverified",
                            color = ParkarColors.TextSecondary,
                            fontSize = 11.sp,
                        )
                    }
                    Icon(
                        imageVector = if (sheetExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = "Expand panel",
                        tint = ParkarColors.TextSecondary,
                    )
                }

                Spacer(Modifier.height(8.dp))

                if (displayedZone != null && bestRec != null) {
                    val distShown = state.routeDistanceMeters ?: bestRec.routeDistanceMeters ?: bestRec.distanceMeters
                    val etaShown = state.routeEtaMinutes ?: bestRec.estimatedMinutes
                    val avail = availabilityEngine.evaluate(displayedZone, state.communityReports)
                    val isSelectedBest = displayedZone.id == bestRec.zone.id

                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(displayedZone.name, color = ParkarColors.TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = (if (state.isStraightLineApprox) "~${distShown}m straight-line" else "${distShown}m route") +
                                    (etaShown?.let { " • $it min" } ?: "") +
                                    " • ${avail.evidenceLabel}",
                                color = ParkarColors.NavigationBlue,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (isSelectedBest && state.activePrediction != null) {
                            Spacer(Modifier.width(6.dp))
                            StatusChipBadge(
                                label = "PRED: ${state.activePrediction.estimatedAvailable} free",
                                color = ParkarColors.NavigationBlue,
                            )
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = bestRec.rankingReason,
                        color = ParkarColors.TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    state.routeModeNotice?.let { notice ->
                        Spacer(Modifier.height(4.dp))
                        Text(notice, color = ParkarColors.AccentYellow, fontSize = 10.sp)
                    }

                    AnimatedVisibility(visible = sheetExpanded) {
                        Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (state.discoveryOutcome.alternatives.isNotEmpty()) {
                                Text("Verified Alternatives", color = ParkarColors.AccentGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                state.discoveryOutcome.alternatives.take(3).forEach { alt ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(ParkarColors.BgPrimary)
                                            .clickable { onSelectZone(alt.zone) }
                                            .padding(10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(alt.zone.name, color = ParkarColors.TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1)
                                        Text("${alt.distanceMeters}m", color = ParkarColors.NavigationBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            if (state.discoveryOutcome.unverifiedAlternatives.isNotEmpty()) {
                                Text("Unverified Nearby Side Lanes (Inspect Signs)", color = ParkarColors.AccentYellow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                state.discoveryOutcome.unverifiedAlternatives.take(2).forEach { uv ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(ParkarColors.BgPrimary)
                                            .clickable { onOpenResult(uv) }
                                            .padding(10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(uv.name, color = ParkarColors.AccentYellow, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1)
                                        val d = LocationTracker.haversineMeters(activeLoc, uv.location).roundToInt()
                                        Text("${d}m • UNVERIFIED", color = ParkarColors.TextSecondary, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onOpenResult(displayedZone) },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                        ) {
                            Text("Details", color = ParkarColors.TextPrimary, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onOpenAiScanner,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                        ) {
                            Icon(Icons.Filled.CameraAlt, null, tint = ParkarColors.AccentGreen, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("AI Cam", color = ParkarColors.AccentGreen, fontSize = 12.sp)
                        }
                        Button(
                            onClick = { onStartNavigation(displayedZone) },
                            modifier = Modifier.weight(1f).height(42.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ParkarColors.AccentGreen, contentColor = ParkarColors.BgPrimary),
                        ) {
                            Icon(Icons.Filled.Navigation, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(s.navigateBtn, fontWeight = FontWeight.Black, fontSize = 13.sp)
                        }
                    }
                } else {
                    Text(
                        text = state.discoveryOutcome.statusMessage,
                        color = ParkarColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                    Text(
                        text = "Try expanding radius (5km/10km), switch vehicle filter, or inspect unverified nearby streets.",
                        color = ParkarColors.TextSecondary,
                        fontSize = 11.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onOpenSearchMap, modifier = Modifier.weight(1f)) {
                            Text("Explore Map", color = ParkarColors.TextPrimary, fontSize = 12.sp)
                        }
                        Button(
                            onClick = { onSelectRadius(10000) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = ParkarColors.AccentGreen, contentColor = ParkarColors.BgPrimary),
                        ) {
                            Text("Expand 10km", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun VehicleSelectionScreen(
    selectedVehicle: VehicleCategory,
    language: AppLanguage,
    s: ParkarStrings,
    onSelect: (VehicleCategory) -> Unit,
    onBackOrContinue: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().background(ParkarColors.BgPrimary).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBackOrContinue) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = ParkarColors.TextPrimary)
            }
            Text(s.selectVehicleTitle, color = ParkarColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Filters eligible parking pockets, travel routes, and automatic recommendations for your vehicle.",
            color = ParkarColors.TextSecondary,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(18.dp))

        VehicleCategory.entries.forEach { cat ->
            val isSelected = cat == selectedVehicle
            val label = when (language) {
                AppLanguage.EN -> cat.labelEn
                AppLanguage.HI -> cat.labelHi
                AppLanguage.MR -> cat.labelMr
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(ParkarColors.CardBg)
                    .border(if (isSelected) 2.dp else 1.dp, if (isSelected) ParkarColors.AccentGreen else ParkarColors.CardBorder, RoundedCornerShape(18.dp))
                    .clickable { onSelect(cat) }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(ParkarColors.BgSecondary), contentAlignment = Alignment.Center) {
                    Icon(vehicleIconFor(cat), null, tint = if (isSelected) ParkarColors.AccentGreen else ParkarColors.TextSecondary)
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(label, color = ParkarColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(cat.descEn, color = ParkarColors.TextSecondary, fontSize = 12.sp)
                }
                Icon(Icons.Filled.CheckCircle, null, tint = if (isSelected) ParkarColors.AccentGreen else ParkarColors.TextSecondary.copy(alpha = 0.25f))
            }
        }
        Spacer(Modifier.weight(1f))
        GreenPrimaryButton(text = s.continueBtn, onClick = onBackOrContinue)
    }
}

fun vehicleIconFor(v: VehicleCategory): ImageVector = when (v) {
    VehicleCategory.CAR -> Icons.Filled.DirectionsCar
    VehicleCategory.TWO_WHEELER -> Icons.Filled.TwoWheeler
    VehicleCategory.BICYCLE -> Icons.AutoMirrored.Filled.DirectionsBike
}
