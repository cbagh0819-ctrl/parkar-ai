package com.parkar.ai.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocalParking
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.parkar.ai.domain.model.AppLanguage
import com.parkar.ai.domain.model.CommunityReport
import com.parkar.ai.domain.model.ParkingSessionItem
import com.parkar.ai.domain.model.ReportKind
import com.parkar.ai.ui.theme.GreenPrimaryButton
import com.parkar.ai.ui.theme.ParkarColors
import com.parkar.ai.ui.theme.ParkarStrings
import com.parkar.ai.ui.theme.StatusChipBadge
import com.parkar.ai.ui.viewmodel.ParkarUiState
import com.parkar.ai.vision.CameraXCaptureController
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun formatRelativeAge(tsMs: Long): String {
    val mins = ((System.currentTimeMillis() - tsMs) / 60_000L).coerceAtLeast(0L)
    return if (mins > 15L) "${mins}m ago (STALE)" else "${mins}m ago"
}

/**
 * SCREEN 10 — COMMUNITY UPDATES (Live Feed + My Reports + Confirm + Report Spot).
 */
@Composable
fun CommunityUpdatesScreen(
    state: ParkarUiState,
    s: ParkarStrings,
    onSubmitDriverReport: (zoneId: String, kind: ReportKind, spaces: Int?, note: String) -> Unit,
    onConfirmReport: (reportId: String) -> Unit,
    onBack: () -> Unit,
) {
    var tabMine by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }

    val displayedReports = remember(state.communityReports, tabMine, state.userProfile) {
        if (!tabMine) state.communityReports
        else state.communityReports.filter {
            it.reporterType == "DRIVER" && (it.note.isNotBlank() || it.confirmations >= 0)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ParkarColors.BgPrimary)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = ParkarColors.TextPrimary)
            }
            Text(s.communityTitle, color = ParkarColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        }

        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterTabPill("Live Reports (${state.communityReports.size})", !tabMine, Modifier.weight(1f)) { tabMine = false }
            FilterTabPill("My Updates", tabMine, Modifier.weight(1f)) { tabMine = true }
        }

        Spacer(Modifier.height(12.dp))
        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (displayedReports.isEmpty()) {
                Text(
                    "No reports recorded yet. Tap '${s.reportSpotBtn}' below to share bay availability or obstructions.",
                    color = ParkarColors.TextSecondary,
                    fontSize = 13.sp,
                )
            } else {
                displayedReports.forEach { rep ->
                    CommunityReportCard(
                        report = rep,
                        onConfirm = { onConfirmReport(rep.id) },
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        GreenPrimaryButton(text = s.reportSpotBtn, onClick = { showCreateDialog = true })
    }

    if (showCreateDialog) {
        var chosenZoneId by remember { mutableStateOf(state.selectedZone?.id ?: state.zones.firstOrNull()?.id ?: "") }
        var chosenKind by remember { mutableStateOf(ReportKind.FREE_SPACES) }
        var spacesCount by remember { mutableIntStateOf(2) }
        var noteText by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = ParkarColors.BgSecondary,
            title = { Text("Submit Community Parking Update", color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("Parking Zone", color = ParkarColors.TextSecondary, fontSize = 11.sp)
                    Spacer(Modifier.height(4.dp))
                    state.zones.take(4).forEach { z ->
                        val sel = z.id == chosenZoneId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) ParkarColors.AccentGreen.copy(alpha = 0.2f) else ParkarColors.CardBg)
                                .clickable { chosenZoneId = z.id }
                                .padding(8.dp),
                        ) {
                            Text(z.name, color = if (sel) ParkarColors.AccentGreen else ParkarColors.TextPrimary, fontSize = 12.sp)
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("Report Type", color = ParkarColors.TextSecondary, fontSize = 11.sp)
                    ReportKind.entries.forEach { k ->
                        val sel = k == chosenKind
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) ParkarColors.NavigationBlue.copy(alpha = 0.25f) else ParkarColors.CardBg)
                                .clickable { chosenKind = k }
                                .padding(8.dp),
                        ) {
                            Text(k.labelEn, color = ParkarColors.TextPrimary, fontSize = 12.sp)
                        }
                    }

                    if (chosenKind == ReportKind.FREE_SPACES) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Free Spaces:", color = ParkarColors.TextPrimary, fontSize = 13.sp)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { if (spacesCount > 1) spacesCount-- }) {
                                    Icon(Icons.Filled.Remove, null, tint = ParkarColors.TextPrimary)
                                }
                                Text("$spacesCount", color = ParkarColors.AccentGreen, fontWeight = FontWeight.Black, fontSize = 16.sp)
                                IconButton(onClick = { if (spacesCount < 25) spacesCount++ }) {
                                    Icon(Icons.Filled.Add, null, tint = ParkarColors.TextPrimary)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("Note (optional)", fontSize = 12.sp) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = ParkarColors.TextPrimary,
                            unfocusedTextColor = ParkarColors.TextPrimary,
                            focusedBorderColor = ParkarColors.AccentGreen,
                            unfocusedBorderColor = ParkarColors.CardBorder,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (chosenZoneId.isNotBlank()) {
                            onSubmitDriverReport(
                                chosenZoneId,
                                chosenKind,
                                if (chosenKind == ReportKind.FREE_SPACES) spacesCount else if (chosenKind == ReportKind.OCCUPIED) 0 else null,
                                noteText.trim(),
                            )
                        }
                        showCreateDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ParkarColors.AccentGreen, contentColor = ParkarColors.BgPrimary),
                ) {
                    Text("Submit", fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel", color = ParkarColors.TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun FilterTabPill(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) ParkarColors.AccentGreen else ParkarColors.CardBg)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) ParkarColors.BgPrimary else ParkarColors.TextSecondary,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun CommunityReportCard(
    report: CommunityReport,
    onConfirm: () -> Unit,
) {
    val isStale = ((System.currentTimeMillis() - report.timestampMs) / 60_000L) > 15L
    val toneColor = when (report.reportKind) {
        ReportKind.FREE_SPACES -> if (isStale) ParkarColors.AccentYellow else ParkarColors.VerifiedGreen
        ReportKind.OCCUPIED, ReportKind.BLOCKED_ENTRANCE -> ParkarColors.RestrictedRed
        ReportKind.INCORRECT_DATA -> ParkarColors.AccentYellow
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ParkarColors.CardBg)
            .border(1.dp, ParkarColors.CardBorder, RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            StatusChipBadge(report.reportKind.labelEn, toneColor)
            Text(formatRelativeAge(report.timestampMs), color = if (isStale) ParkarColors.AccentYellow else ParkarColors.TextSecondary, fontSize = 11.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text(report.zoneName, color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text(
            "${report.reporterType} • ${report.vehicleCategory.labelEn}" +
                (report.availableSpaces?.let { " • $it open" } ?: "") +
                (if (report.hasPhotoEvidence) " • Photo Evidence" else ""),
            color = ParkarColors.TextSecondary,
            fontSize = 12.sp,
        )
        if (report.note.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text("\"${report.note}\"", color = ParkarColors.TextPrimary, fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (report.isDuplicateFlagged) "Duplicate throttled" else "${report.confirmations} driver confirmations",
                color = ParkarColors.NavigationBlue,
                fontSize = 11.sp,
            )
            OutlinedButton(onClick = onConfirm, shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Filled.ThumbUp, null, tint = ParkarColors.AccentGreen, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Confirm", color = ParkarColors.AccentGreen, fontSize = 11.sp)
            }
        }
    }
}

/**
 * SCREEN 11 — SHOPKEEPER MODE (5-Step Guided Evidence Update — NO AI Analysis).
 */
@Composable
fun ShopkeeperModeScreen(
    state: ParkarUiState,
    s: ParkarStrings,
    onActivateCameraX: () -> Unit,
    onReleaseCameras: () -> Unit,
    onSubmitShopkeeper: (zoneId: String, kind: ReportKind, spaces: Int, note: String, photoFile: File?) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hasCam = remember {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
    val cameraX = remember(context) { CameraXCaptureController(context) }

    var selectedZoneId by remember { mutableStateOf(state.selectedZone?.id ?: state.zones.firstOrNull()?.id ?: "") }
    var isAvailable by remember { mutableStateOf(true) }
    var spacesCount by remember { mutableIntStateOf(3) }
    var noteText by remember { mutableStateOf("") }
    var capturedPhoto by remember { mutableStateOf<File?>(null) }
    var showCameraCapture by remember { mutableStateOf(false) }
    var lastConfirmation by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner, showCameraCapture) {
        if (showCameraCapture && hasCam) {
            onActivateCameraX()
        }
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ParkarColors.BgPrimary)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = ParkarColors.TextPrimary)
            }
            Icon(Icons.Filled.Storefront, null, tint = ParkarColors.AccentGreen)
            Spacer(Modifier.width(8.dp))
            Text(s.shopkeeperTitle, color = ParkarColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        }

        Spacer(Modifier.height(6.dp))
        Text(s.shopkeeperStepPrompt, color = ParkarColors.TextSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))

        // Step 1: Select Parking Zone
        StepSectionHeader("Step 1 • Select Nearby Mapped Parking Zone")
        Spacer(Modifier.height(6.dp))
        state.zones.take(5).forEach { z ->
            val sel = z.id == selectedZoneId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(ParkarColors.CardBg)
                    .border(1.dp, if (sel) ParkarColors.AccentGreen else ParkarColors.CardBorder, RoundedCornerShape(12.dp))
                    .clickable { selectedZoneId = z.id }
                    .padding(10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(z.name, color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("${z.corridor} • ${z.compatibleVehicles.joinToString { it.labelEn }}", color = ParkarColors.TextSecondary, fontSize = 11.sp)
                }
                if (sel) Icon(Icons.Filled.CheckCircle, null, tint = ParkarColors.AccentGreen)
            }
        }

        Spacer(Modifier.height(12.dp))
        StepSectionHeader("Step 2 & 3 • Optional Evidence Photo (No AI Analysis)")
        Spacer(Modifier.height(6.dp))
        if (showCameraCapture && hasCam) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, ParkarColors.AccentGreen, RoundedCornerShape(16.dp)),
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
                Button(
                    onClick = {
                        val file = File(context.filesDir, "evidence_shop_${System.currentTimeMillis()}.jpg")
                        cameraX.captureEvidencePhoto(file) { saved ->
                            capturedPhoto = saved
                            cameraX.unbindAll()
                            onReleaseCameras()
                            showCameraCapture = false
                        }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ParkarColors.AccentGreen, contentColor = ParkarColors.BgPrimary),
                ) {
                    Icon(Icons.Filled.PhotoCamera, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Capture Photo", fontWeight = FontWeight.ExtraBold)
                }
            }
        } else {
            OutlinedButton(
                onClick = { if (hasCam) showCameraCapture = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Filled.CameraAlt, null, tint = ParkarColors.AccentGreen)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        capturedPhoto != null -> "Retake Evidence Photo (${capturedPhoto?.name})"
                        hasCam -> "Open Live Camera & Capture Evidence"
                        else -> "Camera Permission Unavailable (Photo Optional)"
                    },
                    color = ParkarColors.TextPrimary,
                    fontSize = 13.sp,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        StepSectionHeader("Step 4 • Availability & Spaces")
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterTabPill("Spaces Open", isAvailable, Modifier.weight(1f)) { isAvailable = true; if (spacesCount == 0) spacesCount = 2 }
            FilterTabPill("Full / Occupied", !isAvailable, Modifier.weight(1f)) { isAvailable = false; spacesCount = 0 }
        }
        if (isAvailable) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ParkarColors.CardBg)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Available Bays Count:", color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (spacesCount > 1) spacesCount-- }) {
                        Icon(Icons.Filled.Remove, null, tint = ParkarColors.TextPrimary)
                    }
                    Text("$spacesCount", color = ParkarColors.AccentGreen, fontSize = 18.sp, fontWeight = FontWeight.Black)
                    IconButton(onClick = { if (spacesCount < 30) spacesCount++ }) {
                        Icon(Icons.Filled.Add, null, tint = ParkarColors.TextPrimary)
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = noteText,
            onValueChange = { noteText = it },
            label = { Text("Shopkeeper note (optional)") },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = ParkarColors.TextPrimary,
                unfocusedTextColor = ParkarColors.TextPrimary,
                focusedBorderColor = ParkarColors.AccentGreen,
                unfocusedBorderColor = ParkarColors.CardBorder,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(14.dp))
        StepSectionHeader("Step 5 • Submit (Does not alter legal municipal rules)")
        Spacer(Modifier.height(8.dp))
        GreenPrimaryButton(
            text = s.submitUpdate,
            onClick = {
                if (selectedZoneId.isNotBlank()) {
                    val kind = if (isAvailable) ReportKind.FREE_SPACES else ReportKind.OCCUPIED
                    onSubmitShopkeeper(selectedZoneId, kind, spacesCount, noteText.trim(), capturedPhoto)
                    val zName = state.zones.firstOrNull { it.id == selectedZoneId }?.name ?: selectedZoneId
                    lastConfirmation = "Recorded $spacesCount open for $zName (${SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())})"
                    noteText = ""
                    capturedPhoto = null
                }
            },
        )

        lastConfirmation?.let { conf ->
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ParkarColors.VerifiedGreen.copy(alpha = 0.16f))
                    .border(1.dp, ParkarColors.VerifiedGreen, RoundedCornerShape(12.dp))
                    .padding(12.dp),
            ) {
                Icon(Icons.Filled.CheckCircle, null, tint = ParkarColors.VerifiedGreen)
                Spacer(Modifier.width(8.dp))
                Text(conf, color = ParkarColors.TextPrimary, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun StepSectionHeader(title: String) {
    Text(title, color = ParkarColors.AccentGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
}

/**
 * SCREEN 13 — PARKING HISTORY (Real Saved Sessions + Details Dialog + Delete Record).
 */
@Composable
fun ParkingHistoryScreen(
    state: ParkarUiState,
    s: ParkarStrings,
    onDeleteSession: (String) -> Unit,
    onBack: () -> Unit,
) {
    var inspected by remember { mutableStateOf<ParkingSessionItem?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ParkarColors.BgPrimary)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = ParkarColors.TextPrimary)
            }
            Text(s.historyTitle, color = ParkarColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        }

        Spacer(Modifier.height(10.dp))
        if (state.sessions.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(ParkarColors.CardBg)
                    .padding(20.dp),
            ) {
                Text(s.noHistoryText, color = ParkarColors.TextSecondary, fontSize = 13.sp)
            }
        } else {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                state.sessions.forEach { sess ->
                    val entryFmt = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(sess.entryTimeMs))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(ParkarColors.CardBg)
                            .border(1.dp, ParkarColors.CardBorder, RoundedCornerShape(16.dp))
                            .clickable { inspected = sess }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                StatusChipBadge(sess.status, if (sess.status == "ACTIVE") ParkarColors.VerifiedGreen else ParkarColors.NavigationBlue)
                                Text(sess.vehicleCategory.labelEn, color = ParkarColors.AccentGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(sess.zoneName, color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text("Entry: $entryFmt • Duration: ${sess.durationMinutes} min", color = ParkarColors.TextSecondary, fontSize = 12.sp)
                        }
                        if (sess.status != "ACTIVE") {
                            IconButton(onClick = { onDeleteSession(sess.id) }) {
                                Icon(Icons.Filled.Delete, "Delete record", tint = ParkarColors.RestrictedRed)
                            }
                        }
                    }
                }
            }
        }
    }

    inspected?.let { item ->
        val fmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
        AlertDialog(
            onDismissRequest = { inspected = null },
            containerColor = ParkarColors.BgSecondary,
            title = { Text(item.zoneName, color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Corridor: ${item.corridor}", color = ParkarColors.TextSecondary, fontSize = 13.sp)
                    Text("Vehicle: ${item.vehicleCategory.labelEn}", color = ParkarColors.TextSecondary, fontSize = 13.sp)
                    Text("Entry: ${fmt.format(Date(item.entryTimeMs))}", color = ParkarColors.TextPrimary, fontSize = 13.sp)
                    Text(
                        "Exit: ${item.exitTimeMs?.let { fmt.format(Date(it)) } ?: "Ongoing"}",
                        color = ParkarColors.TextPrimary,
                        fontSize = 13.sp,
                    )
                    Text("Duration: ${item.durationMinutes} minutes", color = ParkarColors.AccentGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { inspected = null }) {
                    Text("Close", color = ParkarColors.AccentGreen)
                }
            },
        )
    }
}

/**
 * SCREEN 14 — PROFILE & SETTINGS (Auth, Edit Profile, Vehicle, Language EN/HI/MR, Offline Room Cache, Privacy, Logout).
 */
@Composable
fun ProfileSettingsScreen(
    state: ParkarUiState,
    s: ParkarStrings,
    onLogin: (email: String, pw: String) -> Unit,
    onRegister: (name: String, email: String, pw: String, role: String) -> Unit,
    onUpdateProfile: (name: String) -> Unit,
    onLogout: () -> Unit,
    onOpenVehicleSelection: () -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onDownloadOfflineCache: () -> Unit,
    onClearPrivacyData: () -> Unit,
    onUpdateBackendUrl: (String) -> Unit,
    onOpenImpactDashboard: () -> Unit,
    onBack: () -> Unit,
) {
    var showAuthModal by remember { mutableStateOf(false) }
    var showEditModal by remember { mutableStateOf(false) }
    var showBackendDialog by remember { mutableStateOf(false) }
    var showHelpDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ParkarColors.BgPrimary)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = ParkarColors.TextPrimary)
            }
            Text(s.profileTitle, color = ParkarColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        }

        Spacer(Modifier.height(12.dp))

        // Account Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(ParkarColors.CardBg)
                .border(1.dp, ParkarColors.CardBorder, RoundedCornerShape(18.dp))
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(ParkarColors.AccentGreen.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Person, null, tint = ParkarColors.AccentGreen)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(state.userProfile.name, color = ParkarColors.TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                    Text("${state.userProfile.email} • ${state.userProfile.role}", color = ParkarColors.TextSecondary, fontSize = 12.sp)
                }
                StatusChipBadge(
                    label = if (state.userProfile.isAuthenticated) "SIGNED IN" else "GUEST",
                    color = if (state.userProfile.isAuthenticated) ParkarColors.VerifiedGreen else ParkarColors.AccentYellow,
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.userProfile.isAuthenticated) {
                    OutlinedButton(onClick = { showEditModal = true }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Edit, null, tint = ParkarColors.TextPrimary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Edit Profile", color = ParkarColors.TextPrimary, fontSize = 12.sp)
                    }
                    Button(
                        onClick = onLogout,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = ParkarColors.RestrictedRed, contentColor = Color.White),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Logout, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Logout", fontSize = 12.sp)
                    }
                } else {
                    GreenPrimaryButton(text = "Sign In / Register", onClick = { showAuthModal = true })
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // Language Selection Row
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(ParkarColors.CardBg)
                .padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Language, null, tint = ParkarColors.AccentGreen)
                Spacer(Modifier.width(10.dp))
                Text("Language / भाषा / भाषा निवडा", color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppLanguage.entries.forEach { lang ->
                    FilterTabPill(lang.displayName, state.language == lang, Modifier.weight(1f)) { onSelectLanguage(lang) }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        SettingsRowItem(
            icon = Icons.Filled.DirectionsCar,
            title = "Vehicle Preference",
            subtitle = "Active: ${state.selectedVehicle.labelEn}",
            onClick = onOpenVehicleSelection,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(ParkarColors.CardBg)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Notifications", color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("Alert on parking confirmations & stale bays", color = ParkarColors.TextSecondary, fontSize = 11.sp)
            }
            Switch(
                checked = state.notificationsEnabled,
                onCheckedChange = onToggleNotifications,
                colors = SwitchDefaults.colors(checkedThumbColor = ParkarColors.BgPrimary, checkedTrackColor = ParkarColors.AccentGreen),
            )
        }
        Spacer(Modifier.height(8.dp))
        SettingsRowItem(
            icon = Icons.Filled.CloudDownload,
            title = "Offline Maps & Room Rule Cache",
            subtitle = if (state.offlineMapsSaved) {
                val syncStr = state.lastSyncTimestampMs?.let {
                    "Last sync ${SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(it))}"
                } ?: "Cached locally"
                "Saved (${state.zones.size} zones) • $syncStr"
            } else "Download verified zones for offline inspection",
            onClick = onDownloadOfflineCache,
        )
        Spacer(Modifier.height(8.dp))
        SettingsRowItem(
            icon = Icons.Filled.Refresh,
            title = "Backend, AI & Maps Service Status",
            subtitle = "${state.backendUrl} (${if (state.backendOnline) "CONNECTED" else "OFFLINE"}) • " +
                "AI: ${if (state.aiConfiguration.backendAiConfigured) "Ready" else "Off"} • " +
                "Maps: ${if (state.aiConfiguration.androidMapsKeyConfigured) "Google SDK" else "OSM"}",
            onClick = { showBackendDialog = true },
        )
        Spacer(Modifier.height(8.dp))
        SettingsRowItem(
            icon = Icons.Filled.BarChart,
            title = s.impactTitle,
            subtitle = "View verified Nagpur pilot & municipal metrics",
            onClick = onOpenImpactDashboard,
        )
        Spacer(Modifier.height(8.dp))
        SettingsRowItem(
            icon = Icons.Filled.Lock,
            title = "Data & Privacy",
            subtitle = "Clear local history & queued unsynced reports",
            onClick = onClearPrivacyData,
        )
        Spacer(Modifier.height(8.dp))
        SettingsRowItem(
            icon = Icons.AutoMirrored.Filled.HelpOutline,
            title = "Help & Support",
            subtitle = "Compass calibration, map fallback & legality rules",
            onClick = { showHelpDialog = true },
        )
        Spacer(Modifier.height(8.dp))
        SettingsRowItem(
            icon = Icons.Filled.Info,
            title = "About PARKAR AI",
            subtitle = "v3.0.0 • Map-First Discovery, Live Nav & Hybrid AI",
            onClick = { showAboutDialog = true },
        )
    }

    if (showAuthModal) {
        var isRegister by remember { mutableStateOf(false) }
        var name by remember { mutableStateOf("") }
        var email by remember { mutableStateOf("driver@parkar.local") }
        var pw by remember { mutableStateOf("driver123") }
        var role by remember { mutableStateOf("DRIVER") }

        AlertDialog(
            onDismissRequest = { showAuthModal = false },
            containerColor = ParkarColors.BgSecondary,
            title = { Text(if (isRegister) "Create Account" else "Sign In to PARKAR", color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        FilterTabPill("Sign In", !isRegister, Modifier.weight(1f)) { isRegister = false }
                        FilterTabPill("Register", isRegister, Modifier.weight(1f)) { isRegister = true }
                    }
                    if (isRegister) {
                        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            FilterTabPill("Driver", role == "DRIVER", Modifier.weight(1f)) { role = "DRIVER" }
                            FilterTabPill("Shopkeeper", role == "SHOPKEEPER", Modifier.weight(1f)) { role = "SHOPKEEPER" }
                        }
                    }
                    OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, singleLine = true)
                    OutlinedTextField(
                        value = pw,
                        onValueChange = { pw = it },
                        label = { Text("Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                    Text("Local dev default: driver@parkar.local / driver123", color = ParkarColors.TextSecondary, fontSize = 10.sp)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isRegister) onRegister(name.ifBlank { "Driver" }, email, pw, role)
                        else onLogin(email, pw)
                        showAuthModal = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ParkarColors.AccentGreen, contentColor = ParkarColors.BgPrimary),
                ) {
                    Text(if (isRegister) "Create" else "Sign In", fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = { TextButton(onClick = { showAuthModal = false }) { Text("Cancel") } },
        )
    }

    if (showEditModal) {
        var newName by remember { mutableStateOf(state.userProfile.name) }
        AlertDialog(
            onDismissRequest = { showEditModal = false },
            containerColor = ParkarColors.BgSecondary,
            title = { Text("Edit Profile Name", color = ParkarColors.TextPrimary) },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it }, singleLine = true) },
            confirmButton = {
                Button(onClick = { onUpdateProfile(newName.trim()); showEditModal = false }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showEditModal = false }) { Text("Cancel") } },
        )
    }

    if (showBackendDialog) {
        var url by remember { mutableStateOf(state.backendUrl) }
        AlertDialog(
            onDismissRequest = { showBackendDialog = false },
            containerColor = ParkarColors.BgSecondary,
            title = { Text("FastAPI Backend URL", color = ParkarColors.TextPrimary) },
            text = {
                Column {
                    OutlinedTextField(value = url, onValueChange = { url = it }, singleLine = true)
                    Spacer(Modifier.height(6.dp))
                    Text("USB ADB reverse uses http://127.0.0.1:8000; Emulator uses http://10.0.2.2:8000.", color = ParkarColors.TextSecondary, fontSize = 11.sp)
                }
            },
            confirmButton = {
                Button(onClick = { onUpdateBackendUrl(url); showBackendDialog = false }) { Text("Connect") }
            },
            dismissButton = { TextButton(onClick = { showBackendDialog = false }) { Text("Cancel") } },
        )
    }

    if (showHelpDialog) {
        AlertDialog(
            onDismissRequest = { showHelpDialog = false },
            containerColor = ParkarColors.BgSecondary,
            title = { Text("Help & Support", color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "1. Calibrate compass in a figure-8 if arrows wobble.\n2. Reports older than 15 minutes turn STALE.\n3. Unverified alleys appear Yellow and require on-site sign inspection.",
                    color = ParkarColors.TextSecondary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = { TextButton(onClick = { showHelpDialog = false }) { Text("OK", color = ParkarColors.AccentGreen) } },
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            containerColor = ParkarColors.BgSecondary,
            title = { Text("About PARKAR AI (v3.0.0)", color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Find Parking. Navigate Smarter.\nMap-first automatic side-lane parking discovery, deterministic municipal legality verification, live turn-by-turn & AR navigation, backend Gemini Vision scene & sign analysis, and offline Room + WorkManager sync.",
                    color = ParkarColors.TextSecondary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = { TextButton(onClick = { showAboutDialog = false }) { Text("Close", color = ParkarColors.AccentGreen) } },
        )
    }
}

/**
 * Unified Activity Tab (`ActivityHubScreen`) connecting Community Updates, AI Vision/Signs,
 * AR Scanner, Shopkeeper Mode, Parking Confirmation, and Parking History cleanly in 1 tap.
 */
@Composable
fun ActivityHubScreen(
    state: ParkarUiState,
    s: ParkarStrings,
    onOpenAiVision: () -> Unit,
    onOpenArScanner: () -> Unit,
    onOpenCommunity: () -> Unit,
    onOpenShopkeeper: () -> Unit,
    onOpenConfirmPark: () -> Unit,
    onOpenHistory: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ParkarColors.BgPrimary)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(s.navActivity, color = ParkarColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Text("AI Vision scanners, live crowd updates, shopkeeper ledger & parking sessions", color = ParkarColors.TextSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))

        SettingsRowItem(
            icon = Icons.Filled.AutoAwesome,
            title = s.aiAnalysisTitle,
            subtitle = "Analyze road bays & parking signs via backend Gemini Vision",
            onClick = onOpenAiVision,
        )
        SettingsRowItem(
            icon = Icons.Filled.QrCodeScanner,
            title = s.scannerTitle,
            subtitle = "ARCore & Compass street bearing cone scanner",
            onClick = onOpenArScanner,
        )
        SettingsRowItem(
            icon = Icons.Filled.Groups,
            title = s.communityTitle,
            subtitle = "${state.communityReports.size} live driver & shopkeeper reports",
            onClick = onOpenCommunity,
        )
        SettingsRowItem(
            icon = Icons.Filled.Storefront,
            title = s.shopkeeperTitle,
            subtitle = "5-step shopfront bay update with optional photo evidence",
            onClick = onOpenShopkeeper,
        )
        SettingsRowItem(
            icon = Icons.Filled.LocalParking,
            title = if (state.activeSession != null) "Active Session (${state.activeSession.zoneName})" else "Confirm Parking Session",
            subtitle = if (state.activeSession != null) "Tap to end session ('I Left')" else "Tap to log 'I Parked Here'",
            onClick = onOpenConfirmPark,
        )
        SettingsRowItem(
            icon = Icons.Filled.History,
            title = s.historyTitle,
            subtitle = "${state.sessions.size} saved parking sessions",
            onClick = onOpenHistory,
        )
    }
}

@Composable
private fun SettingsRowItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ParkarColors.CardBg)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = ParkarColors.NavigationBlue)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(subtitle, color = ParkarColors.TextSecondary, fontSize = 11.sp)
        }
    }
}

/**
 * SCREEN 15 — CITY IMPACT DASHBOARD (Live App Metrics + Explicit DEMO DATA Banner).
 */
@Composable
fun CityImpactScreen(
    state: ParkarUiState,
    s: ParkarStrings,
    onRefresh: () -> Unit,
    onOpenMap: () -> Unit,
    onOpenCommunity: () -> Unit,
    onBack: () -> Unit,
) {
    val stats = state.impactStats

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ParkarColors.BgPrimary)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = ParkarColors.TextPrimary)
                }
                Text(s.impactTitle, color = ParkarColors.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Filled.Refresh, "Refresh metrics", tint = ParkarColors.AccentGreen)
            }
        }

        if (stats.isDemoMode) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ParkarColors.AccentYellow.copy(alpha = 0.16f))
                    .border(1.dp, ParkarColors.AccentYellow, RoundedCornerShape(12.dp))
                    .padding(12.dp),
            ) {
                StatusChipBadge("DEMO DATA", ParkarColors.AccentYellow)
                Spacer(Modifier.width(10.dp))
                Text(
                    "Nagpur pilot demonstration fixtures active. Metrics reflect live recorded sessions and reports only.",
                    color = ParkarColors.TextPrimary,
                    fontSize = 11.sp,
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ImpactStatCard("Mapped Zones", "${stats.totalZonesMapped}", "Verified: ${stats.verifiedZonesCount}", ParkarColors.NavigationBlue, Modifier.weight(1f))
            ImpactStatCard("Reported Open", "${stats.openSpacesReported}", "From fresh logs", ParkarColors.VerifiedGreen, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ImpactStatCard("Parking Sessions", "${stats.parkingSessionsCount}", "Confirmed diversions: ${stats.activeDiversionConfirmed}", ParkarColors.AccentGreen, Modifier.weight(1f))
            ImpactStatCard("Community Reports", "${stats.communityReportsCount}", "Drivers & shopkeepers", ParkarColors.AccentYellow, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        ImpactStatCard(
            title = "User-Reported Avg Search Time",
            value = stats.avgSearchMinutes?.let { "${"%.1f".format(it)} min" } ?: "Not collected",
            subtitle = "Calculated only when drivers explicitly log search time on confirmation.",
            accent = ParkarColors.NavigationBlue,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(18.dp))
        GreenPrimaryButton(text = "Explore Side Lanes on Map", onClick = onOpenMap)
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onOpenCommunity, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(24.dp)) {
            Text(s.communityTitle, color = ParkarColors.TextPrimary, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ImpactStatCard(
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(ParkarColors.CardBg)
            .border(1.dp, ParkarColors.CardBorder, RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        Text(title, color = ParkarColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(value, color = accent, fontSize = 24.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, color = ParkarColors.TextSecondary, fontSize = 11.sp)
    }
}
