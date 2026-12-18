package com.parkar.ai.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CompassCalibration
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.LocalParking
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.ar.core.Session
import com.parkar.ai.ar.ArDirectionGlSurfaceView
import com.parkar.ai.compass.CompassTracker
import com.parkar.ai.domain.availability.ParkingAvailabilityEngine
import com.parkar.ai.domain.model.ArAvailabilityStatus
import com.parkar.ai.domain.model.AvailabilityState
import com.parkar.ai.domain.model.CameraOwner
import com.parkar.ai.domain.model.GeoPoint
import com.parkar.ai.domain.model.LegalityStatus
import com.parkar.ai.domain.model.ParkingZone
import com.parkar.ai.location.LocationTracker
import com.parkar.ai.navigation.NavigationPhase
import com.parkar.ai.parking.ParkingRulesEngine
import com.parkar.ai.ui.components.ParkarInteractiveMap
import com.parkar.ai.ui.components.ZonePinTone
import com.parkar.ai.ui.components.classifyZonePinTone
import com.parkar.ai.ui.theme.GreenPrimaryButton
import com.parkar.ai.ui.theme.ParkarColors
import com.parkar.ai.ui.theme.ParkarStrings
import com.parkar.ai.ui.theme.StatusChipBadge
import com.parkar.ai.ui.viewmodel.AIAnalysisUiState
import com.parkar.ai.ui.viewmodel.ParkarUiState
import com.parkar.ai.vision.CameraXCaptureController
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Single-owner live camera surface (ARCore OR CameraX, never simultaneous).
 */
@Composable
private fun LiveCameraOrFallbackSurface(
    hasCameraPermission: Boolean,
    arSession: Session?,
    arAvailable: Boolean,
    bearingOffsetDeg: Float,
    show3DArrow: Boolean,
    onResumeAr: (Activity) -> Unit,
    onActivateCameraX: () -> Unit,
    onReleaseCameras: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = context as? Activity
    val cameraXController = remember(context) { CameraXCaptureController(context) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    val latestOffset by rememberUpdatedState(bearingOffsetDeg)
    val latestSession by rememberUpdatedState(arSession)
    val latestShowArrow by rememberUpdatedState(show3DArrow)

    DisposableEffect(lifecycleOwner, hasCameraPermission, arAvailable) {
        if (!hasCameraPermission) {
            onDispose { }
        } else {
            fun acquire() {
                if (arAvailable && activity != null) {
                    cameraXController.unbindAll()
                    onResumeAr(activity)
                } else {
                    onActivateCameraX()
                    previewViewRef?.let { pv -> cameraXController.bindPreview(lifecycleOwner, pv, enableCapture = false) {} }
                }
            }
            acquire()
            val obs = LifecycleEventObserver { _, ev ->
                when (ev) {
                    Lifecycle.Event.ON_RESUME -> acquire()
                    Lifecycle.Event.ON_PAUSE -> {
                        cameraXController.unbindAll()
                        onReleaseCameras()
                    }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(obs)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(obs)
                cameraXController.unbindAll()
                onReleaseCameras()
            }
        }
    }

    if (!hasCameraPermission) {
        Box(modifier = Modifier.fillMaxSize().background(ParkarColors.BgPrimary), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Icon(Icons.Filled.CompassCalibration, null, tint = ParkarColors.AccentYellow, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(10.dp))
                Text("Camera permission required for live AR camera", color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold)
                Text("Map turn-by-turn navigation & GPS bearing overlays work without camera.", color = ParkarColors.TextSecondary, fontSize = 12.sp)
            }
        }
        return
    }

    if (arAvailable && arSession != null) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                ArDirectionGlSurfaceView(
                    context = ctx,
                    getBearingOffsetDeg = { latestOffset },
                    getSession = { latestSession },
                    showArrow = { latestShowArrow },
                )
            },
        )
    } else {
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        previewViewRef = this
                        cameraXController.bindPreview(lifecycleOwner, this, enableCapture = false) {}
                    }
                },
            )
            if (show3DArrow) {
                ScreenSpaceBearingArrow(bearingOffsetDeg, Modifier.align(Alignment.Center).size(150.dp))
            }
        }
    }
}

@Composable
private fun ScreenSpaceBearingArrow(bearingOffsetDeg: Float, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        rotate(degrees = bearingOffsetDeg, pivot = center) {
            val w = size.width
            val h = size.height
            val p = Path().apply {
                moveTo(w * 0.5f, h * 0.12f)
                lineTo(w * 0.80f, h * 0.62f)
                lineTo(w * 0.60f, h * 0.62f)
                lineTo(w * 0.60f, h * 0.88f)
                lineTo(w * 0.40f, h * 0.88f)
                lineTo(w * 0.40f, h * 0.62f)
                lineTo(w * 0.20f, h * 0.62f)
                close()
            }
            drawPath(p, color = ParkarColors.AccentGreen.copy(alpha = 0.9f))
        }
    }
}

/**
 * AI FEATURE 1 & 2 SCREEN — Visual Parking Analysis + Parking Sign Recognition + Evidence Consent & Delete
 */
@Composable
fun AiVisionAndSignScreen(
    state: ParkarUiState,
    aiState: AIAnalysisUiState,
    s: ParkarStrings,
    onActivateCameraX: () -> Unit,
    onReleaseCameras: () -> Unit,
    onAnalyzeScene: (photoFile: File, zoneId: String?, consent: Boolean) -> Unit,
    onAnalyzeSign: (photoFile: File, zoneId: String?, consent: Boolean) -> Unit,
    onDeleteObservation: (obsId: String, isScene: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hasCam = remember {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
    val cameraX = remember(context) { CameraXCaptureController(context) }
    var consentChecked by remember { mutableStateOf(true) }
    var signMode by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, hasCam) {
        if (hasCam) onActivateCameraX()
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_PAUSE) {
                cameraX.unbindAll()
                onReleaseCameras()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            cameraX.unbindAll()
            onReleaseCameras()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(ParkarColors.BgPrimary).verticalScroll(rememberScrollState()).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = ParkarColors.TextPrimary) }
            Icon(Icons.Filled.AutoAwesome, null, tint = ParkarColors.AccentGreen)
            Spacer(Modifier.width(8.dp))
            Text(s.aiAnalysisTitle, color = ParkarColors.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
        }

        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusChipBadge(
                label = if (state.aiConfiguration.backendAiConfigured) "Backend Gemini: ${state.aiConfiguration.modelVersion}" else "AI Key Unconfigured on Backend",
                color = if (state.aiConfiguration.backendAiConfigured) ParkarColors.VerifiedGreen else ParkarColors.AccentYellow,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "AI analyzes a single compressed photo ONLY when requested. Visual detections NEVER overwrite verified municipal legality rules.",
            color = ParkarColors.TextSecondary,
            fontSize = 11.sp,
        )

        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !signMode,
                onClick = { signMode = false },
                label = { Text("Scene Gap Scan", fontSize = 12.sp) },
                modifier = Modifier.weight(1f),
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ParkarColors.AccentGreen, selectedLabelColor = ParkarColors.BgPrimary),
            )
            FilterChip(
                selected = signMode,
                onClick = { signMode = true },
                label = { Text("Sign Reader OCR", fontSize = 12.sp) },
                modifier = Modifier.weight(1f),
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ParkarColors.NavigationBlue, selectedLabelColor = Color.White),
            )
        }

        Spacer(Modifier.height(8.dp))
        if (hasCam) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, ParkarColors.AccentGreen.copy(alpha = 0.6f), RoundedCornerShape(16.dp)),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            cameraX.bindPreview(lifecycleOwner, this, enableCapture = true) {}
                        }
                    },
                )
            }
        } else {
            Box(
                modifier = Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(16.dp)).background(ParkarColors.CardBg),
                contentAlignment = Alignment.Center,
            ) {
                Text("Grant Camera permission to analyze parking bays or street signs.", color = ParkarColors.AccentYellow, fontSize = 12.sp)
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = consentChecked, onCheckedChange = { consentChecked = it }, colors = CheckboxDefaults.colors(checkedColor = ParkarColors.AccentGreen))
            Text("Consent to store compressed photo evidence with observation (can delete anytime)", color = ParkarColors.TextSecondary, fontSize = 11.sp)
        }

        if (aiState.isAnalyzing) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ParkarColors.AccentGreen)
            Spacer(Modifier.height(6.dp))
        }

        GreenPrimaryButton(
            text = if (signMode) "Capture & Analyze Parking Sign" else "Capture & Analyze Street Area",
            enabled = hasCam && !aiState.isAnalyzing,
            onClick = {
                val outFile = File(context.cacheDir, "ai_cap_${System.currentTimeMillis()}.jpg")
                cameraX.captureEvidencePhoto(outFile) { saved ->
                    if (saved != null) {
                        val zId = state.selectedZone?.id
                        if (signMode) onAnalyzeSign(saved, zId, consentChecked)
                        else onAnalyzeScene(saved, zId, consentChecked)
                    }
                }
            },
        )

        if (aiState.lastStatusMsg.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(aiState.lastStatusMsg, color = ParkarColors.NavigationBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }

        aiState.lastScene?.let { sc ->
            Spacer(Modifier.height(12.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(ParkarColors.CardBg)
                    .border(1.dp, ParkarColors.CardBorder, RoundedCornerShape(16.dp))
                    .padding(14.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    StatusChipBadge("SCENE: ${sc.analysisStatus}", if (sc.analysisStatus == "CANDIDATE") ParkarColors.VerifiedGreen else ParkarColors.AccentYellow)
                    if (sc.photoStored) {
                        IconButton(onClick = { onDeleteObservation(sc.observationId, true) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Filled.Delete, "Delete photo", tint = ParkarColors.RestrictedRed)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Vehicles: ${sc.vehicleCount ?: "--"} • Empty Areas: ${sc.possibleEmptyAreas ?: "--"} • Side-Lane Candidate: ${sc.sideLaneCandidate}",
                    color = ParkarColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
                Text("Restriction Sign Visible: ${sc.visibleRestrictionSign} • Markings: ${sc.roadMarkings}", color = ParkarColors.TextSecondary, fontSize = 12.sp)
                Text("Confidence: ${(sc.confidence * 100).roundToInt()}% (${sc.modelVersion})", color = ParkarColors.NavigationBlue, fontSize = 11.sp)
                Spacer(Modifier.height(4.dp))
                Text(sc.summary, color = ParkarColors.TextPrimary, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                Text(sc.legalNotice, color = ParkarColors.AccentYellow, fontSize = 10.sp)
            }
        }

        aiState.lastSign?.let { sg ->
            Spacer(Modifier.height(12.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(ParkarColors.CardBg)
                    .border(1.dp, ParkarColors.CardBorder, RoundedCornerShape(16.dp))
                    .padding(14.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    StatusChipBadge("SIGN: ${sg.detectedCategory}", if (sg.detectedCategory == "NO_PARKING") ParkarColors.RestrictedRed else ParkarColors.AccentYellow)
                    if (sg.photoStored) {
                        IconButton(onClick = { onDeleteObservation(sg.observationId, false) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Filled.Delete, "Delete sign evidence", tint = ParkarColors.RestrictedRed)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("Extracted Text: ${sg.extractedText.ifBlank { "(none legible)" }}", color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("Suggested Status: ${sg.suggestedVerificationState} • Confidence: ${(sg.confidence * 100).roundToInt()}%", color = ParkarColors.NavigationBlue, fontSize = 12.sp)
                Text(sg.possibleRestriction, color = ParkarColors.TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                Text(sg.legalNotice, color = ParkarColors.AccentYellow, fontSize = 10.sp)
            }
        }
    }
}

/**
 * SCREEN 6 — AR STREET SCANNER (Bearing + ARCore/CameraX + link to AI Vision)
 */
@Composable
fun ArStreetScannerScreen(
    state: ParkarUiState,
    s: ParkarStrings,
    arSession: Session?,
    onResumeAr: (Activity) -> Unit,
    onActivateCameraX: () -> Unit,
    onReleaseCameras: () -> Unit,
    onCalibrateCompass: () -> Unit,
    onSelectCandidate: (ParkingZone) -> Unit,
    onOpenAiVision: () -> Unit,
    onSwitchToMap: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val hasCam = remember {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
    val topCandidate = state.scannerCandidates.firstOrNull()
    val arCapable = state.arStatus.availability != ArAvailabilityStatus.UNSUPPORTED_DEVICE

    Box(modifier = Modifier.fillMaxSize().background(ParkarColors.BgPrimary)) {
        LiveCameraOrFallbackSurface(
            hasCameraPermission = hasCam,
            arSession = arSession,
            arAvailable = arCapable && state.activeCameraOwner == CameraOwner.ARCORE,
            bearingOffsetDeg = topCandidate?.headingDeltaDeg ?: 0f,
            show3DArrow = topCandidate != null,
            onResumeAr = onResumeAr,
            onActivateCameraX = onActivateCameraX,
            onReleaseCameras = onReleaseCameras,
        )

        Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(ParkarColors.BgPrimary.copy(alpha = 0.88f))
                    .border(1.dp, ParkarColors.CardBorder, RoundedCornerShape(18.dp))
                    .padding(12.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack, modifier = Modifier.size(32.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = ParkarColors.TextPrimary) }
                        Text(s.scannerTitle, color = ParkarColors.TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusChipBadge("AI Photo", ParkarColors.AccentGreen)
                        Text("Analyze", color = ParkarColors.AccentGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = onOpenAiVision))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(CompassTracker.formatCardinalHeading(state.compassTelemetry.azimuthDeg), color = ParkarColors.AccentGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Text(state.arStatus.trackingConfidenceLabel, color = ParkarColors.NavigationBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("Calibrate", color = ParkarColors.AccentYellow, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = onCalibrateCompass))
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(ParkarColors.BgSecondary.copy(alpha = 0.92f))
                    .border(1.dp, ParkarColors.CardBorder, RoundedCornerShape(20.dp))
                    .padding(14.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Nearby Candidates (${state.scannerCandidates.size})", color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("Map View", color = ParkarColors.NavigationBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = onSwitchToMap))
                }
                Spacer(Modifier.height(8.dp))
                state.scannerCandidates.take(3).forEach { cand ->
                    val legColor = when (cand.legality.status) {
                        LegalityStatus.LEGAL_VERIFIED -> ParkarColors.VerifiedGreen
                        LegalityStatus.UNVERIFIED, LegalityStatus.RESTRICTED_TIME -> ParkarColors.AccentYellow
                        else -> ParkarColors.RestrictedRed
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(ParkarColors.CardBg)
                            .clickable { onSelectCandidate(cand.zone) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            StatusChipBadge(cand.legality.status.name.replace("_", " "), legColor)
                            Spacer(Modifier.height(4.dp))
                            Text(cand.entrance.name, color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text("${cand.distanceMeters}m • Offset ${cand.headingDeltaDeg.roundToInt()}°", color = ParkarColors.TextSecondary, fontSize = 11.sp)
                        }
                        Icon(Icons.Filled.Navigation, null, tint = ParkarColors.AccentGreen)
                    }
                }
            }
        }
    }
}

/**
 * SCREEN 7 — PARKING RESULT (Legality + Freshness + Predicted Availability Card + Actions)
 */
@Composable
fun ParkingResultScreen(
    state: ParkarUiState,
    s: ParkarStrings,
    rulesEngine: ParkingRulesEngine,
    availabilityEngine: ParkingAvailabilityEngine,
    onRefreshPrediction: (zoneId: String) -> Unit,
    onNavigateLive: () -> Unit,
    onViewMap: () -> Unit,
    onConfirmPark: () -> Unit,
    onBack: () -> Unit,
) {
    val zone = state.selectedZone ?: state.zones.firstOrNull()
    LaunchedEffect(zone?.id) {
        zone?.id?.let { onRefreshPrediction(it) }
    }

    Column(modifier = Modifier.fillMaxSize().background(ParkarColors.BgPrimary).verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = ParkarColors.TextPrimary) }
            Text(s.parkingResultTitle, color = ParkarColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        }
        if (zone == null) {
            Text("No parking zone selected.", color = ParkarColors.TextSecondary)
            return@Column
        }

        val legality = rulesEngine.evaluate(zone, state.selectedVehicle)
        val availability = availabilityEngine.evaluate(zone, state.communityReports)
        val activeLoc = remember(state.useDemoLocation, state.demoLocation, state.locationTelemetry) {
            val l = state.locationTelemetry
            if (!state.useDemoLocation && l.lat != null && l.lng != null) GeoPoint(l.lat, l.lng) else state.demoLocation
        }
        val distM = LocationTracker.haversineMeters(activeLoc, zone.location).roundToInt()
        val tone = classifyZonePinTone(zone, state.selectedVehicle, state.communityReports, rulesEngine, availabilityEngine)

        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(tone.color.copy(alpha = 0.14f))
                .border(1.5.dp, tone.color, RoundedCornerShape(20.dp))
                .padding(16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusChipBadge(legality.status.name.replace("_", " "), tone.color)
                if (legality.isDemoFixture) StatusChipBadge("DEMO DATA", ParkarColors.AccentYellow)
            }
            Spacer(Modifier.height(8.dp))
            Text(zone.name, color = ParkarColors.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            Text("${zone.corridor} • $distM m straight-line • ${zone.feeLabel}", color = ParkarColors.TextSecondary, fontSize = 13.sp)
        }

        Spacer(Modifier.height(12.dp))
        ResultDetailCard(
            title = "Legal & Vehicle Rules",
            value = legality.status.name.replace("_", " "),
            detail = "${legality.explanation} (Source: ${legality.authoritySource})",
            accent = tone.color,
        )
        Spacer(Modifier.height(10.dp))
        ResultDetailCard(
            title = "Reported Availability & Freshness",
            value = when (availability.state) {
                AvailabilityState.AVAILABLE_REPORTED -> "${availability.availableSpacesReported} open reported"
                AvailabilityState.FULL_REPORTED -> "Full reported"
                AvailabilityState.STALE -> "STALE (${availability.freshnessMinutes ?: 0}m ago)"
                AvailabilityState.UNCERTAIN -> "Conflicting reports — verify"
                else -> "Unknown"
            },
            detail = availability.evidenceLabel,
            accent = if (availability.state == AvailabilityState.AVAILABLE_REPORTED) ParkarColors.VerifiedGreen else ParkarColors.AccentYellow,
        )

        state.activePrediction?.takeIf { it.zoneId == zone.id }?.let { pred ->
            Spacer(Modifier.height(10.dp))
            ResultDetailCard(
                title = "Predicted Arrival Availability (${pred.status})",
                value = "${pred.estimatedAvailable} est. open (${pred.expectedOccupancyPct.roundToInt()}% occupied)",
                detail = "${pred.label} • Confidence ${(pred.confidence * 100).roundToInt()}% • ${pred.trainingDataCoverage} historical events (${pred.modelVersion})",
                accent = ParkarColors.NavigationBlue,
            )
        }

        Spacer(Modifier.height(16.dp))
        GreenPrimaryButton(text = s.navigateBtn, onClick = onNavigateLive)
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onViewMap, modifier = Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(24.dp)) {
                Text(s.viewMapBtn, color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = onConfirmPark,
                enabled = legality.status == LegalityStatus.LEGAL_VERIFIED,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ParkarColors.NavigationBlue, contentColor = Color.White),
            ) {
                Text(s.iParkedHere, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ResultDetailCard(title: String, value: String, detail: String, accent: Color) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ParkarColors.CardBg)
            .border(1.dp, ParkarColors.CardBorder, RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        Text(title, color = ParkarColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(value, color = accent, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(4.dp))
        Text(detail, color = ParkarColors.TextSecondary, fontSize = 12.sp)
    }
}

/**
 * SCREEN 8 — GOOGLE MAPS-STYLE LIVE TURN-BY-TURN NAVIGATION + AR SWITCH
 */
@Composable
fun ArNavigationScreen(
    state: ParkarUiState,
    s: ParkarStrings,
    rulesEngine: ParkingRulesEngine,
    availabilityEngine: ParkingAvailabilityEngine,
    arSession: Session?,
    onResumeAr: (Activity) -> Unit,
    onActivateCameraX: () -> Unit,
    onReleaseCameras: () -> Unit,
    onStartNav: () -> Unit,
    onEndNav: () -> Unit,
    onConfirmArrivalPark: () -> Unit,
    onSelectZone: (ParkingZone) -> Unit,
    onManualLocationPicked: (GeoPoint) -> Unit,
) {
    val context = LocalContext.current
    val hasCam = remember {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
    var useArMode by remember { mutableStateOf(false) }
    var manualPinMode by remember { mutableStateOf(false) }

    val nav = state.navigationState
    val targetZone = nav.targetZone ?: state.selectedZone ?: state.discoveryOutcome.bestRecommendation?.zone ?: state.zones.firstOrNull()
    val activeLoc = remember(state.useDemoLocation, state.demoLocation, state.locationTelemetry, nav.snappedLocation) {
        nav.snappedLocation ?: state.locationTelemetry.let {
            if (!state.useDemoLocation && it.lat != null && it.lng != null) GeoPoint(it.lat, it.lng) else state.demoLocation
        }
    }

    LaunchedEffect(targetZone?.id) {
        if (!nav.isNavigating && targetZone != null) {
            onStartNav()
        }
    }

    val remainingM = if (nav.isNavigating) nav.remainingRouteMeters else (state.routeDistanceMeters ?: state.guidance?.distanceMeters ?: 0)
    val etaMin = if (nav.isNavigating) nav.remainingEtaMinutes else state.routeEtaMinutes
    val inst = if (nav.isNavigating) nav.nextInstruction else state.turnInstruction
    val arCapable = state.arStatus.availability != ArAvailabilityStatus.UNSUPPORTED_DEVICE

    Box(modifier = Modifier.fillMaxSize().background(ParkarColors.BgPrimary)) {
        if (useArMode) {
            LiveCameraOrFallbackSurface(
                hasCameraPermission = hasCam,
                arSession = arSession,
                arAvailable = arCapable && state.activeCameraOwner == CameraOwner.ARCORE,
                bearingOffsetDeg = state.guidance?.headingOffsetDeg ?: 0f,
                show3DArrow = targetZone != null,
                onResumeAr = onResumeAr,
                onActivateCameraX = onActivateCameraX,
                onReleaseCameras = onReleaseCameras,
            )
        } else {
            ParkarInteractiveMap(
                modifier = Modifier.fillMaxSize(),
                userLocation = activeLoc,
                zones = listOfNotNull(targetZone) + state.recommendations.map { it.zone }.take(4),
                selectedZoneId = targetZone?.id,
                routeWaypoints = if (nav.isNavigating && nav.routeWaypoints.isNotEmpty()) nav.routeWaypoints else state.routeWaypoints,
                roadSegments = state.roadSegments,
                selectedVehicle = state.selectedVehicle,
                reports = state.communityReports,
                rulesEngine = rulesEngine,
                availabilityEngine = availabilityEngine,
                isOffline = state.isOffline,
                hasLocationPermission = state.locationTelemetry.hasFinePermission || state.locationTelemetry.hasCoarsePermission,
                manualPinMode = manualPinMode,
                onToggleManualPinMode = { manualPinMode = !manualPinMode },
                onSelectZone = onSelectZone,
                onManualLocationPicked = {
                    manualPinMode = false
                    onManualLocationPicked(it)
                },
            )
        }

        Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            // Top Live Turn-By-Turn Banner
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(ParkarColors.BgPrimary.copy(alpha = 0.92f))
                    .border(
                        1.5.dp,
                        when (nav.phase) {
                            NavigationPhase.ARRIVED -> ParkarColors.VerifiedGreen
                            NavigationPhase.OFF_ROUTE_REROUTING -> ParkarColors.AccentYellow
                            else -> ParkarColors.AccentGreen
                        },
                        RoundedCornerShape(18.dp),
                    )
                    .padding(14.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Directions, null, tint = ParkarColors.AccentGreen, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(inst, color = ParkarColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Black, maxLines = 2)
                            val distTxt = if (nav.isStraightLineApprox) "~${remainingM}m approx" else "${remainingM}m route left"
                            val speedKmh = (nav.currentSpeedMps * 3.6f).roundToInt()
                            Text(
                                text = "$distTxt" + (etaMin?.let { " • $it min ETA" } ?: "") + (if (speedKmh > 0) " • $speedKmh km/h" else ""),
                                color = ParkarColors.AccentGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { useArMode = !useArMode },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Filled.ViewInAr, null, tint = ParkarColors.NavigationBlue, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useArMode) "Map" else "AR", color = ParkarColors.NavigationBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                nav.gpsAccuracyWarning?.let { w ->
                    Spacer(Modifier.height(6.dp))
                    Text(w, color = ParkarColors.AccentYellow, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                if (nav.phase == NavigationPhase.OFF_ROUTE_REROUTING) {
                    Spacer(Modifier.height(6.dp))
                    StatusChipBadge("OFF ROUTE (${nav.offRouteDistanceMeters}m) — REROUTING...", ParkarColors.AccentYellow)
                } else if (nav.phase == NavigationPhase.ARRIVED) {
                    Spacer(Modifier.height(6.dp))
                    StatusChipBadge("ARRIVED AT PARKING ENTRANCE", ParkarColors.VerifiedGreen)
                }
            }

            // Bottom Control Deck
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(ParkarColors.CardBg.copy(alpha = 0.95f))
                    .border(1.dp, ParkarColors.CardBorder, RoundedCornerShape(20.dp))
                    .padding(14.dp),
            ) {
                Text(targetZone?.name ?: "Select destination", color = ParkarColors.TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                Text(
                    "Vehicle: ${state.selectedVehicle.shortChipEn} • Foreground service tracking ${if (nav.isNavigating) "ACTIVE" else "IDLE"}",
                    color = ParkarColors.TextSecondary,
                    fontSize = 11.sp,
                )
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onEndNav, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                        Text(s.exitAr, color = ParkarColors.RestrictedRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            targetZone?.let { z ->
                                val uri = Uri.parse("google.navigation:q=${z.location.lat},${z.location.lng}")
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("Google Maps", color = ParkarColors.NavigationBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(8.dp))
                GreenPrimaryButton(text = s.iParkedHere, onClick = onConfirmArrivalPark)
            }
        }
    }
}

/**
 * SCREEN 9 — SIDE-LANE DISCOVERY MAP (4-Color Pins + Filters + Search + Legend + Pin Details)
 */
@Composable
fun SideLaneDiscoveryMapScreen(
    state: ParkarUiState,
    s: ParkarStrings,
    rulesEngine: ParkingRulesEngine,
    availabilityEngine: ParkingAvailabilityEngine,
    onSearchChange: (String) -> Unit,
    onStatusFilterChange: (String) -> Unit,
    onDistanceFilterChange: (Int?) -> Unit,
    onCorridorSelect: (String) -> Unit,
    onDiscoverLiveOsm: () -> Unit,
    onSelectZone: (ParkingZone) -> Unit,
    onManualLocationPicked: (GeoPoint) -> Unit,
    onOpenResult: () -> Unit,
    onStartNavigate: () -> Unit,
    onConfirmPark: () -> Unit,
    onBack: () -> Unit,
) {
    var manualPinMode by remember { mutableStateOf(false) }
    val activeLoc = remember(state.useDemoLocation, state.demoLocation, state.locationTelemetry) {
        val l = state.locationTelemetry
        if (!state.useDemoLocation && l.lat != null && l.lng != null) GeoPoint(l.lat, l.lng) else state.demoLocation
    }

    val filteredZones = remember(
        state.zones, state.searchQuery, state.mapStatusFilter, state.mapMaxDistanceMeters,
        state.selectedCorridor, state.selectedVehicle, state.communityReports, activeLoc,
    ) {
        state.zones.filter { z ->
            val qOk = state.searchQuery.isBlank() || z.name.contains(state.searchQuery, true) || z.corridor.contains(state.searchQuery, true)
            val corrOk = state.selectedCorridor == "All" || state.selectedCorridor == "Live GPS" || z.corridor.equals(state.selectedCorridor, true)
            val dist = LocationTracker.haversineMeters(activeLoc, z.location)
            val distOk = state.mapMaxDistanceMeters == null || dist <= state.mapMaxDistanceMeters
            val leg = rulesEngine.evaluate(z, state.selectedVehicle)
            val avail = availabilityEngine.evaluate(z, state.communityReports)
            val statusOk = when (state.mapStatusFilter) {
                "LEGAL_ONLY" -> leg.status == LegalityStatus.LEGAL_VERIFIED
                "AVAILABLE" -> leg.status == LegalityStatus.LEGAL_VERIFIED && avail.state == AvailabilityState.AVAILABLE_REPORTED
                "RESTRICTED" -> leg.status in setOf(LegalityStatus.ILLEGAL, LegalityStatus.BLOCKED, LegalityStatus.VEHICLE_INCOMPATIBLE, LegalityStatus.RESTRICTED_TIME)
                else -> true
            }
            qOk && corrOk && distOk && statusOk
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(ParkarColors.BgPrimary).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = ParkarColors.TextPrimary) }
            Text(s.mapTitle, color = ParkarColors.TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, modifier = Modifier.weight(1f))
            Text(
                text = if (state.isDiscoveringOsm) "Scanning OSM..." else "Discover OSM",
                color = ParkarColors.NavigationBlue,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(onClick = onDiscoverLiveOsm).padding(6.dp),
            )
        }

        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text(s.searchHint, color = ParkarColors.TextSecondary, fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = ParkarColors.AccentGreen) },
            trailingIcon = {
                if (state.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) { Icon(Icons.Filled.Close, null, tint = ParkarColors.TextSecondary) }
                }
            },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = ParkarColors.TextPrimary,
                unfocusedTextColor = ParkarColors.TextPrimary,
                focusedBorderColor = ParkarColors.AccentGreen,
                unfocusedBorderColor = ParkarColors.CardBorder,
                focusedContainerColor = ParkarColors.CardBg,
                unfocusedContainerColor = ParkarColors.CardBg,
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("All", "Live GPS", "Sitabuldi", "Dharampeth", "Sadar").forEach { c ->
                FilterChip(
                    selected = state.selectedCorridor == c,
                    onClick = { onCorridorSelect(c) },
                    label = { Text(c, fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ParkarColors.AccentGreen, selectedLabelColor = ParkarColors.BgPrimary),
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("All" to "All", "LEGAL_ONLY" to "Legal", "AVAILABLE" to "Open", "RESTRICTED" to "Restricted").forEach { (key, lbl) ->
                FilterChip(
                    selected = state.mapStatusFilter == key,
                    onClick = { onStatusFilterChange(key) },
                    label = { Text(lbl, fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ParkarColors.NavigationBlue, selectedLabelColor = Color.White),
                )
            }
            listOf(null to "Any", 500 to "500m", 1000 to "1km", 2000 to "2km").forEach { (d, lbl) ->
                FilterChip(
                    selected = state.mapMaxDistanceMeters == d,
                    onClick = { onDistanceFilterChange(d) },
                    label = { Text(lbl, fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ParkarColors.AccentYellow, selectedLabelColor = ParkarColors.BgPrimary),
                )
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            ParkarInteractiveMap(
                modifier = Modifier.fillMaxSize(),
                userLocation = activeLoc,
                zones = filteredZones,
                selectedZoneId = state.selectedZone?.id,
                routeWaypoints = state.routeWaypoints,
                roadSegments = state.roadSegments,
                selectedVehicle = state.selectedVehicle,
                reports = state.communityReports,
                rulesEngine = rulesEngine,
                availabilityEngine = availabilityEngine,
                isOffline = state.isOffline,
                hasLocationPermission = state.locationTelemetry.hasFinePermission || state.locationTelemetry.hasCoarsePermission,
                manualPinMode = manualPinMode,
                onToggleManualPinMode = { manualPinMode = !manualPinMode },
                onSelectZone = onSelectZone,
                onManualLocationPicked = {
                    manualPinMode = false
                    onManualLocationPicked(it)
                },
            )
        }

        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            LegendItem("Verified Open", ParkarColors.VerifiedGreen)
            LegendItem("Unknown", ParkarColors.UnknownGrey)
            LegendItem("Unverified/Stale", ParkarColors.AccentYellow)
            LegendItem("Restricted", ParkarColors.RestrictedRed)
        }

        val chosen = state.selectedZone?.takeIf { sel -> filteredZones.any { it.id == sel.id } } ?: filteredZones.firstOrNull()
        if (chosen != null) {
            val leg = rulesEngine.evaluate(chosen, state.selectedVehicle)
            val avail = availabilityEngine.evaluate(chosen, state.communityReports)
            val tone = classifyZonePinTone(chosen, state.selectedVehicle, state.communityReports, rulesEngine, availabilityEngine)
            val distM = LocationTracker.haversineMeters(activeLoc, chosen.location).roundToInt()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(ParkarColors.CardBg)
                    .border(1.dp, tone.color.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                    .padding(12.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    StatusChipBadge(leg.status.name.replace("_", " "), tone.color)
                    Text("${state.routeDistanceMeters ?: distM}m • Cap: ${chosen.totalCapacity ?: "?"}", color = ParkarColors.NavigationBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(4.dp))
                Text(chosen.name, color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("${avail.evidenceLabel} • Source: ${chosen.dataSource}", color = ParkarColors.TextSecondary, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onSelectZone(chosen); onOpenResult() }, modifier = Modifier.weight(1f)) { Text("Details", color = ParkarColors.TextPrimary, fontSize = 12.sp) }
                    Button(
                        onClick = { onSelectZone(chosen); onStartNavigate() },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = ParkarColors.AccentGreen, contentColor = ParkarColors.BgPrimary),
                    ) { Text(s.navigateBtn, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp) }
                    Button(
                        onClick = { onSelectZone(chosen); onConfirmPark() },
                        enabled = leg.status == LegalityStatus.LEGAL_VERIFIED,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = ParkarColors.NavigationBlue, contentColor = Color.White),
                    ) { Text("Park", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                }
            }
        }
    }
}

@Composable
private fun LegendItem(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(color))
        Text(label, color = ParkarColors.TextSecondary, fontSize = 9.sp)
    }
}

/**
 * SCREEN 12 — PARKING CONFIRMATION ("I Parked Here" + "I Left")
 */
@Composable
fun ParkingConfirmationScreen(
    state: ParkarUiState,
    s: ParkarStrings,
    rulesEngine: ParkingRulesEngine,
    onSelectZone: (ParkingZone) -> Unit,
    onConfirmParked: (zoneId: String, searchTimeMins: Double?) -> Unit,
    onConfirmLeft: () -> Unit,
    onBack: () -> Unit,
) {
    var recordSearchTime by remember { mutableStateOf(false) }
    var searchMinsSlider by remember { mutableFloatStateOf(4f) }
    val activeSess = state.activeSession
    val selectedZone = state.selectedZone ?: state.discoveryOutcome.bestRecommendation?.zone ?: state.zones.firstOrNull()

    Column(modifier = Modifier.fillMaxSize().background(ParkarColors.BgPrimary).verticalScroll(rememberScrollState()).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = ParkarColors.TextPrimary) }
            Text("Parking Confirmation", color = ParkarColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.height(14.dp))

        if (activeSess != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(ParkarColors.VerifiedGreen.copy(alpha = 0.14f))
                    .border(1.5.dp, ParkarColors.VerifiedGreen, RoundedCornerShape(20.dp))
                    .padding(18.dp),
            ) {
                StatusChipBadge("ACTIVE SESSION", ParkarColors.VerifiedGreen)
                Spacer(Modifier.height(8.dp))
                Text(activeSess.zoneName, color = ParkarColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                Text("Vehicle: ${activeSess.vehicleCategory.labelEn}", color = ParkarColors.TextSecondary, fontSize = 13.sp)
                Text("Entry: ${SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(activeSess.entryTimeMs))}", color = ParkarColors.TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = onConfirmLeft,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(25.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ParkarColors.RestrictedRed, contentColor = Color.White),
                ) { Text(s.iLeft, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp) }
            }
        } else {
            val legalZones = state.zones.filter { rulesEngine.evaluate(it, state.selectedVehicle).status == LegalityStatus.LEGAL_VERIFIED }
            val chosen = selectedZone?.takeIf { z -> legalZones.any { it.id == z.id } } ?: legalZones.firstOrNull()
            if (chosen == null) {
                Text("No legally verified parking bays compatible with ${state.selectedVehicle.labelEn}.", color = ParkarColors.RestrictedRed)
                return@Column
            }

            legalZones.take(4).forEach { z ->
                val sel = z.id == chosen.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ParkarColors.CardBg)
                        .border(1.dp, if (sel) ParkarColors.AccentGreen else ParkarColors.CardBorder, RoundedCornerShape(14.dp))
                        .clickable { onSelectZone(z) }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.LocalParking, null, tint = if (sel) ParkarColors.AccentGreen else ParkarColors.TextSecondary)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(z.name, color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("${z.corridor} • ${z.reportedAvailable} open reported", color = ParkarColors.TextSecondary, fontSize = 11.sp)
                    }
                    if (sel) Icon(Icons.Filled.CheckCircle, null, tint = ParkarColors.AccentGreen)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = recordSearchTime, onCheckedChange = { recordSearchTime = it }, colors = CheckboxDefaults.colors(checkedColor = ParkarColors.AccentGreen))
                Text("Log my actual search time (minutes)", color = ParkarColors.TextPrimary, fontSize = 12.sp)
            }
            if (recordSearchTime) {
                Text("${searchMinsSlider.toInt()} minutes", color = ParkarColors.AccentGreen, fontWeight = FontWeight.Bold)
                Slider(value = searchMinsSlider, onValueChange = { searchMinsSlider = it }, valueRange = 1f..20f, colors = SliderDefaults.colors(thumbColor = ParkarColors.AccentGreen, activeTrackColor = ParkarColors.AccentGreen))
            }

            Spacer(Modifier.height(14.dp))
            GreenPrimaryButton(text = s.iParkedHere, onClick = { onConfirmParked(chosen.id, if (recordSearchTime) searchMinsSlider.toDouble() else null) })
        }
    }
}
