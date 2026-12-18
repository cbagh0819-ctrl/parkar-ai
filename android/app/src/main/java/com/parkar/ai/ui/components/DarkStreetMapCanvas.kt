package com.parkar.ai.ui.components

import android.view.ViewGroup
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PinDrop
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.maps.CameraUpdateFactory as GmsCameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition as GmsCameraPosition
import com.google.android.gms.maps.model.LatLng as GmsLatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import com.parkar.ai.config.AIProviderConfig
import com.parkar.ai.domain.availability.ParkingAvailabilityEngine
import com.parkar.ai.domain.model.AvailabilityState
import com.parkar.ai.domain.model.CommunityReport
import com.parkar.ai.domain.model.GeoPoint
import com.parkar.ai.domain.model.LegalityStatus
import com.parkar.ai.domain.model.ParkingZone
import com.parkar.ai.domain.model.RoadSegment
import com.parkar.ai.domain.model.VehicleCategory
import com.parkar.ai.location.LocationTracker
import com.parkar.ai.parking.ParkingRulesEngine
import com.parkar.ai.ui.theme.ParkarColors
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource

/**
 * Section 11 4-color marker semantics:
 * - GREEN: Verified legal parking with recent availability evidence
 * - YELLOW: Unverified, uncertain, or stale availability
 * - RED: Verified restriction or incompatible vehicle or full
 * - GREY: Verified legal parking where availability is UNKNOWN
 */
enum class ZonePinTone(val hex: String, val color: Color, val googleHue: Float) {
    GREEN("#22C55E", ParkarColors.VerifiedGreen, BitmapDescriptorFactory.HUE_GREEN),
    YELLOW("#FFD43B", ParkarColors.AccentYellow, BitmapDescriptorFactory.HUE_YELLOW),
    RED("#FF4D4D", ParkarColors.RestrictedRed, BitmapDescriptorFactory.HUE_RED),
    GREY("#7A8699", ParkarColors.UnknownGrey, BitmapDescriptorFactory.HUE_AZURE),
}

fun classifyZonePinTone(
    zone: ParkingZone,
    vehicle: VehicleCategory,
    reports: List<CommunityReport>,
    rulesEngine: ParkingRulesEngine,
    availabilityEngine: ParkingAvailabilityEngine,
): ZonePinTone {
    val legal = rulesEngine.evaluate(zone, vehicle)
    val avail = availabilityEngine.evaluate(zone, reports)
    return when {
        legal.status == LegalityStatus.ILLEGAL ||
            legal.status == LegalityStatus.BLOCKED ||
            legal.status == LegalityStatus.RESTRICTED_TIME ||
            legal.status == LegalityStatus.VEHICLE_INCOMPATIBLE ||
            avail.state == AvailabilityState.FULL_REPORTED -> ZonePinTone.RED

        legal.status == LegalityStatus.LEGAL_VERIFIED &&
            avail.state == AvailabilityState.AVAILABLE_REPORTED -> ZonePinTone.GREEN

        legal.status == LegalityStatus.LEGAL_VERIFIED &&
            avail.state == AvailabilityState.UNKNOWN -> ZonePinTone.GREY

        else -> ZonePinTone.YELLOW
    }
}

private const val GOOGLE_DARK_MAP_STYLE = """
[
  {"elementType": "geometry", "stylers": [{"color": "#0e1a29"}]},
  {"elementType": "labels.text.fill", "stylers": [{"color": "#8fa3b8"}]},
  {"elementType": "labels.text.stroke", "stylers": [{"color": "#0b1420"}]},
  {"featureType": "road", "elementType": "geometry", "stylers": [{"color": "#1c334d"}]},
  {"featureType": "road.arterial", "elementType": "geometry", "stylers": [{"color": "#27476b"}]},
  {"featureType": "road.highway", "elementType": "geometry", "stylers": [{"color": "#335c88"}]},
  {"featureType": "water", "elementType": "geometry", "stylers": [{"color": "#08101a"}]},
  {"featureType": "poi", "stylers": [{"visibility": "off"}]}
]
"""

private const val OPENFREEMAP_DARK_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"

private const val DARK_RASTER_STYLE_JSON = """
{
  "version": 8,
  "sources": {
    "osm-raster": {
      "type": "raster",
      "tiles": ["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],
      "tileSize": 256,
      "attribution": "© OpenStreetMap contributors"
    }
  },
  "layers": [
    {
      "id": "osm-raster-layer",
      "type": "raster",
      "source": "osm-raster",
      "minzoom": 0,
      "maxzoom": 19
    }
  ]
}
"""

private fun buildZonesGeoJson(
    userLocation: GeoPoint,
    zones: List<ParkingZone>,
    selectedZoneId: String?,
    vehicle: VehicleCategory,
    reports: List<CommunityReport>,
    rulesEngine: ParkingRulesEngine,
    availabilityEngine: ParkingAvailabilityEngine,
): String {
    val features = zones.joinToString(",") { z ->
        val tone = classifyZonePinTone(z, vehicle, reports, rulesEngine, availabilityEngine)
        val radius = if (z.id == selectedZoneId) 12.0 else 9.0
        val distM = LocationTracker.haversineMeters(userLocation, z.location).roundToInt()
        val label = "${distM}m"
        val safeName = z.name.replace("\"", "\\\"")
        """
        {
          "type": "Feature",
          "properties": {
            "id": "${z.id}",
            "name": "$safeName",
            "distLabel": "$label",
            "color": "${tone.hex}",
            "radius": $radius
          },
          "geometry": {
            "type": "Point",
            "coordinates": [${z.location.lng}, ${z.location.lat}]
          }
        }
        """.trimIndent()
    }
    return """{"type":"FeatureCollection","features":[$features]}"""
}

private fun buildRouteGeoJson(waypoints: List<GeoPoint>): String {
    if (waypoints.size < 2) return """{"type":"FeatureCollection","features":[]}"""
    val coords = waypoints.joinToString(",") { "[${it.lng},${it.lat}]" }
    return """
    {
      "type": "FeatureCollection",
      "features": [
        {
          "type": "Feature",
          "properties": {},
          "geometry": {
            "type": "LineString",
            "coordinates": [$coords]
          }
        }
      ]
    }
    """.trimIndent()
}

private fun buildUserGeoJson(pt: GeoPoint): String = """
{
  "type": "FeatureCollection",
  "features": [
    {
      "type": "Feature",
      "properties": {},
      "geometry": {
        "type": "Point",
        "coordinates": [${pt.lng}, ${pt.lat}]
      }
    }
  ]
}
""".trimIndent()

/**
 * Interactive Map component supporting:
 * 1. Google Maps SDK for Android (`GoogleMap`) when `MAPS_ANDROID_API_KEY` is configured in `android/secrets.properties` & device is online.
 * 2. Live OpenStreetMap MapLibre dark raster tiles with GeoJSON layers & distance labels when no Google Maps key is supplied yet.
 * 3. Instant Offline Vector Street Canvas (`DarkStreetMapCanvas`) when offline or toggled manually.
 */
@Composable
fun ParkarInteractiveMap(
    modifier: Modifier = Modifier,
    userLocation: GeoPoint,
    zones: List<ParkingZone>,
    selectedZoneId: String?,
    routeWaypoints: List<GeoPoint>,
    roadSegments: List<RoadSegment>,
    selectedVehicle: VehicleCategory,
    reports: List<CommunityReport>,
    rulesEngine: ParkingRulesEngine,
    availabilityEngine: ParkingAvailabilityEngine,
    isOffline: Boolean,
    hasLocationPermission: Boolean = false,
    manualPinMode: Boolean,
    topBadgeOffset: androidx.compose.ui.unit.Dp = 10.dp,
    onToggleManualPinMode: () -> Unit,
    onSelectZone: (ParkingZone) -> Unit,
    onManualLocationPicked: (GeoPoint) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val hasGoogleKey = remember { AIProviderConfig.hasAndroidMapsKey() }
    var mapLoadFailed by remember { mutableStateOf(false) }
    var useVectorFallback by remember { mutableStateOf(false) }
    var zoomLevel by remember { mutableStateOf(14.5) }
    var mapLibreRef by remember { mutableStateOf<MapLibreMap?>(null) }

    val cameraPositionState = rememberCameraPositionState {
        position = GmsCameraPosition.fromLatLngZoom(GmsLatLng(userLocation.lat, userLocation.lng), 16f)
    }

    val zonesGeoJson = remember(userLocation, zones, selectedZoneId, selectedVehicle, reports) {
        buildZonesGeoJson(userLocation, zones, selectedZoneId, selectedVehicle, reports, rulesEngine, availabilityEngine)
    }
    val routeGeoJson = remember(routeWaypoints) { buildRouteGeoJson(routeWaypoints) }
    val userGeoJson = remember(userLocation) { buildUserGeoJson(userLocation) }

    val latestZones by rememberUpdatedState(zones)
    val latestManualMode by rememberUpdatedState(manualPinMode)
    val latestOnSelectZone by rememberUpdatedState(onSelectZone)
    val latestOnManualPick by rememberUpdatedState(onManualLocationPicked)

    Box(modifier = modifier.clip(RoundedCornerShape(18.dp)).background(ParkarColors.BgPrimary)) {
        when {
            hasGoogleKey && !isOffline && !useVectorFallback -> {
                LaunchedEffect(userLocation) {
                    runCatching {
                        cameraPositionState.animate(
                            GmsCameraUpdateFactory.newLatLngZoom(GmsLatLng(userLocation.lat, userLocation.lng), zoomLevel.toFloat()),
                            450,
                        )
                    }
                }
                GoogleMap(
                    modifier = Modifier.fillMaxSize(),
                    cameraPositionState = cameraPositionState,
                    properties = MapProperties(
                        isMyLocationEnabled = hasLocationPermission,
                        isTrafficEnabled = selectedVehicle != VehicleCategory.BICYCLE,
                        mapStyleOptions = MapStyleOptions(GOOGLE_DARK_MAP_STYLE),
                    ),
                    uiSettings = MapUiSettings(
                        zoomControlsEnabled = false,
                        myLocationButtonEnabled = false,
                        compassEnabled = true,
                        rotationGesturesEnabled = true,
                        tiltGesturesEnabled = true,
                    ),
                    onMapClick = { latLng ->
                        if (manualPinMode) {
                            onManualLocationPicked(GeoPoint(latLng.latitude, latLng.longitude))
                        }
                    },
                ) {
                    if (routeWaypoints.size >= 2) {
                        Polyline(
                            points = routeWaypoints.map { GmsLatLng(it.lat, it.lng) },
                            color = ParkarColors.NavigationBlue,
                            width = 12f,
                        )
                    }
                    Marker(
                        state = MarkerState(position = GmsLatLng(userLocation.lat, userLocation.lng)),
                        title = "You",
                        icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE),
                    )
                    zones.forEach { z ->
                        val tone = classifyZonePinTone(z, selectedVehicle, reports, rulesEngine, availabilityEngine)
                        val distM = LocationTracker.haversineMeters(userLocation, z.location).roundToInt()
                        Marker(
                            state = MarkerState(position = GmsLatLng(z.location.lat, z.location.lng)),
                            title = z.name,
                            snippet = "${distM}m • ${z.feeLabel}",
                            icon = BitmapDescriptorFactory.defaultMarker(tone.googleHue),
                            onClick = {
                                onSelectZone(z)
                                false
                            },
                        )
                    }
                }
            }

            !isOffline && !mapLoadFailed && !useVectorFallback -> {
                val mapView = remember {
                    runCatching {
                        MapLibre.getInstance(context.applicationContext)
                        MapView(context).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            onCreate(null)
                            addOnDidFailLoadingMapListener { mapLoadFailed = true }
                        }
                    }.getOrNull()
                }

                if (mapView == null) {
                    mapLoadFailed = true
                } else {
                    DisposableEffect(lifecycleOwner, mapView) {
                        val observer = LifecycleEventObserver { _, event ->
                            runCatching {
                                when (event) {
                                    Lifecycle.Event.ON_START -> mapView.onStart()
                                    Lifecycle.Event.ON_RESUME -> mapView.onResume()
                                    Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                                    Lifecycle.Event.ON_STOP -> mapView.onStop()
                                    Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                                    else -> Unit
                                }
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        runCatching {
                            mapView.onStart()
                            mapView.onResume()
                        }
                        onDispose {
                            lifecycleOwner.lifecycle.removeObserver(observer)
                            runCatching {
                                mapView.onPause()
                                mapView.onStop()
                                mapView.onDestroy()
                            }
                        }
                    }

                    LaunchedEffect(mapLibreRef, zonesGeoJson, routeGeoJson, userGeoJson) {
                        mapLibreRef?.getStyle { style ->
                            style.getSourceAs<GeoJsonSource>("parkar-zones-src")?.setGeoJson(zonesGeoJson)
                            style.getSourceAs<GeoJsonSource>("parkar-route-src")?.setGeoJson(routeGeoJson)
                            style.getSourceAs<GeoJsonSource>("parkar-user-src")?.setGeoJson(userGeoJson)
                        }
                    }

                    LaunchedEffect(mapLibreRef, userLocation) {
                        mapLibreRef?.animateCamera(
                            CameraUpdateFactory.newLatLngZoom(
                                LatLng(userLocation.lat, userLocation.lng),
                                zoomLevel,
                            ),
                            450,
                        )
                    }

                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = {
                            mapView.getMapAsync { map ->
                                mapLibreRef = map
                                map.uiSettings.isAttributionEnabled = false
                                map.uiSettings.isLogoEnabled = false
                                map.uiSettings.isCompassEnabled = true
                                map.uiSettings.isRotateGesturesEnabled = true
                                map.cameraPosition = CameraPosition.Builder()
                                    .target(LatLng(userLocation.lat, userLocation.lng))
                                    .zoom(zoomLevel)
                                    .build()

                                map.setStyle(Style.Builder().fromUri(OPENFREEMAP_DARK_STYLE_URL)) { style ->
                                    style.addSource(GeoJsonSource("parkar-route-src", routeGeoJson))
                                    style.addSource(GeoJsonSource("parkar-zones-src", zonesGeoJson))
                                    style.addSource(GeoJsonSource("parkar-user-src", userGeoJson))

                                    style.addLayer(
                                        LineLayer("parkar-route-layer", "parkar-route-src").withProperties(
                                            PropertyFactory.lineColor("#42A5F5"),
                                            PropertyFactory.lineWidth(5.0f),
                                            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                                            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                                        )
                                    )
                                    style.addLayer(
                                        CircleLayer("parkar-zones-layer", "parkar-zones-src").withProperties(
                                            PropertyFactory.circleColor(Expression.get("color")),
                                            PropertyFactory.circleRadius(Expression.toNumber(Expression.get("radius"))),
                                            PropertyFactory.circleStrokeColor("#FFFFFF"),
                                            PropertyFactory.circleStrokeWidth(2.0f),
                                        )
                                    )
                                    style.addLayer(
                                        SymbolLayer("parkar-zones-label-layer", "parkar-zones-src").withProperties(
                                            PropertyFactory.textField(Expression.get("distLabel")),
                                            PropertyFactory.textSize(10.5f),
                                            PropertyFactory.textColor("#FFFFFF"),
                                            PropertyFactory.textHaloColor("#0B1420"),
                                            PropertyFactory.textHaloWidth(1.5f),
                                            PropertyFactory.textOffset(arrayOf(0f, 1.4f)),
                                        )
                                    )
                                    style.addLayer(
                                        CircleLayer("parkar-user-layer", "parkar-user-src").withProperties(
                                            PropertyFactory.circleColor("#42A5F5"),
                                            PropertyFactory.circleRadius(8.0f),
                                            PropertyFactory.circleStrokeColor("#FFFFFF"),
                                            PropertyFactory.circleStrokeWidth(2.5f),
                                        )
                                    )
                                }

                                map.addOnMapClickListener { latLng ->
                                    val clickedPt = GeoPoint(latLng.latitude, latLng.longitude)
                                    val nearest = latestZones.minByOrNull { z ->
                                        LocationTracker.haversineMeters(clickedPt, z.location)
                                    }
                                    if (nearest != null && LocationTracker.haversineMeters(clickedPt, nearest.location) <= 70.0) {
                                        latestOnSelectZone(nearest)
                                    } else if (latestManualMode) {
                                        latestOnManualPick(clickedPt)
                                    }
                                    true
                                }
                            }
                            mapView
                        },
                    )
                }
            }

            else -> {
                DarkStreetMapCanvas(
                    modifier = Modifier.fillMaxSize(),
                    userLocation = userLocation,
                    zones = zones,
                    selectedZoneId = selectedZoneId,
                    routeWaypoints = routeWaypoints,
                    roadSegments = roadSegments,
                    selectedVehicle = selectedVehicle,
                    reports = reports,
                    rulesEngine = rulesEngine,
                    availabilityEngine = availabilityEngine,
                    manualPinMode = manualPinMode,
                    onSelectZone = onSelectZone,
                    onManualLocationPicked = onManualLocationPicked,
                )
            }
        }

        // Top map mode pill
        val badgeText = when {
            isOffline || useVectorFallback || mapLoadFailed -> "Offline Vector Grid"
            hasGoogleKey -> "Google Maps Live"
            else -> "OSM Vector Live"
        }
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = topBadgeOffset)
                .clip(RoundedCornerShape(10.dp))
                .background(ParkarColors.BgPrimary.copy(alpha = 0.88f))
                .border(1.dp, ParkarColors.CardBorder, RoundedCornerShape(10.dp))
                .clickable { useVectorFallback = !useVectorFallback }
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = badgeText,
                color = if (!isOffline && !useVectorFallback) ParkarColors.AccentGreen else ParkarColors.AccentYellow,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        // Map controls: Pin manual location, Recenter, Zoom +/-
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MapIconControl(
                icon = { Icon(Icons.Filled.PinDrop, "Pin location", tint = if (manualPinMode) ParkarColors.BgPrimary else ParkarColors.AccentYellow, modifier = Modifier.size(18.dp)) },
                bg = if (manualPinMode) ParkarColors.AccentYellow else ParkarColors.CardBg.copy(alpha = 0.92f),
                onClick = onToggleManualPinMode,
            )
            MapIconControl(
                icon = { Icon(Icons.Filled.MyLocation, "Recenter", tint = ParkarColors.NavigationBlue, modifier = Modifier.size(18.dp)) },
                onClick = {
                    if (hasGoogleKey && !isOffline && !useVectorFallback) {
                        scope.launch {
                            runCatching {
                                cameraPositionState.animate(
                                    GmsCameraUpdateFactory.newLatLngZoom(GmsLatLng(userLocation.lat, userLocation.lng), zoomLevel.toFloat()),
                                    350,
                                )
                            }
                        }
                    } else {
                        mapLibreRef?.animateCamera(
                            CameraUpdateFactory.newLatLngZoom(LatLng(userLocation.lat, userLocation.lng), zoomLevel),
                            350,
                        )
                    }
                },
            )
            MapIconControl(
                icon = { Icon(Icons.Filled.Add, "Zoom in", tint = ParkarColors.TextPrimary, modifier = Modifier.size(18.dp)) },
                onClick = {
                    zoomLevel = (zoomLevel + 1.0).coerceAtMost(19.0)
                    if (hasGoogleKey && !isOffline && !useVectorFallback) {
                        scope.launch { runCatching { cameraPositionState.animate(GmsCameraUpdateFactory.zoomTo(zoomLevel.toFloat()), 250) } }
                    } else {
                        mapLibreRef?.animateCamera(CameraUpdateFactory.zoomTo(zoomLevel), 250)
                    }
                },
            )
            MapIconControl(
                icon = { Icon(Icons.Filled.Remove, "Zoom out", tint = ParkarColors.TextPrimary, modifier = Modifier.size(18.dp)) },
                onClick = {
                    zoomLevel = (zoomLevel - 1.0).coerceAtLeast(12.0)
                    if (hasGoogleKey && !isOffline && !useVectorFallback) {
                        scope.launch { runCatching { cameraPositionState.animate(GmsCameraUpdateFactory.zoomTo(zoomLevel.toFloat()), 250) } }
                    } else {
                        mapLibreRef?.animateCamera(CameraUpdateFactory.zoomTo(zoomLevel), 250)
                    }
                },
            )
        }
    }
}

@Composable
private fun MapIconControl(
    icon: @Composable () -> Unit,
    bg: Color = ParkarColors.CardBg.copy(alpha = 0.92f),
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, ParkarColors.CardBorder, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        icon()
    }
}

@Composable
fun DarkStreetMapCanvas(
    modifier: Modifier = Modifier,
    userLocation: GeoPoint,
    zones: List<ParkingZone>,
    selectedZoneId: String?,
    routeWaypoints: List<GeoPoint>,
    roadSegments: List<RoadSegment>,
    selectedVehicle: VehicleCategory,
    reports: List<CommunityReport>,
    rulesEngine: ParkingRulesEngine,
    availabilityEngine: ParkingAvailabilityEngine,
    manualPinMode: Boolean,
    onSelectZone: (ParkingZone) -> Unit,
    onManualLocationPicked: (GeoPoint) -> Unit,
) {
    var scaleMetersSpan by remember { mutableStateOf(650f) }
    var panOffsetPx by remember { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }

    val metersPerLatDeg = 111320.0
    val metersPerLngDeg = (111320.0 * cos(Math.toRadians(userLocation.lat))).coerceAtLeast(25000.0)

    fun toScreen(pt: GeoPoint, w: Float, h: Float): Offset {
        val dxMeters = (pt.lng - userLocation.lng) * metersPerLngDeg
        val dyMeters = (pt.lat - userLocation.lat) * metersPerLatDeg
        val pxPerMeter = (minOf(w, h) / scaleMetersSpan)
        return Offset(
            x = (w / 2f) + (dxMeters.toFloat() * pxPerMeter) + panOffsetPx.x,
            y = (h / 2f) - (dyMeters.toFloat() * pxPerMeter) + panOffsetPx.y,
        )
    }

    fun toGeoPoint(screen: Offset, w: Float, h: Float): GeoPoint {
        val pxPerMeter = (minOf(w, h) / scaleMetersSpan).coerceAtLeast(0.05f)
        val dxMeters = (screen.x - (w / 2f) - panOffsetPx.x) / pxPerMeter
        val dyMeters = ((h / 2f) + panOffsetPx.y - screen.y) / pxPerMeter
        return GeoPoint(
            lat = userLocation.lat + (dyMeters / metersPerLatDeg),
            lng = userLocation.lng + (dxMeters / metersPerLngDeg),
        )
    }

    val latestZones by rememberUpdatedState(zones)
    val latestManual by rememberUpdatedState(manualPinMode)

    Canvas(
        modifier = modifier
            .background(ParkarColors.BgPrimary)
            .onSizeChanged { canvasSize = it }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    panOffsetPx += pan
                    scaleMetersSpan = (scaleMetersSpan / zoom).coerceIn(180f, 3500f)
                }
            }
            .pointerInput(userLocation, scaleMetersSpan, panOffsetPx) {
                detectTapGestures { tap ->
                    val w = canvasSize.width.toFloat()
                    val h = canvasSize.height.toFloat()
                    val hitZone = latestZones.firstOrNull { z ->
                        val p = toScreen(z.location, w, h)
                        (p - tap).getDistance() <= 54f
                    }
                    if (hitZone != null) {
                        onSelectZone(hitZone)
                    } else if (latestManual) {
                        onManualLocationPicked(toGeoPoint(tap, w, h))
                    }
                }
            },
    ) {
        val w = size.width
        val h = size.height

        val step = 56f
        var x = 0f
        while (x < w) {
            drawLine(ParkarColors.CardBg.copy(alpha = 0.45f), Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
            x += step
        }
        var y = 0f
        while (y < h) {
            drawLine(ParkarColors.CardBg.copy(alpha = 0.45f), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
            y += step
        }

        for (seg in roadSegments) {
            if (seg.points.size < 2) continue
            val path = Path()
            seg.points.forEachIndexed { idx, gp ->
                val p = toScreen(gp, w, h)
                if (idx == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            drawPath(
                path = path,
                color = if (seg.isMainRoad) Color(0xFF284664) else Color(0xFF1A314A),
                style = Stroke(width = if (seg.isMainRoad) 11f else 6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }

        if (routeWaypoints.size >= 2) {
            val rPath = Path()
            routeWaypoints.forEachIndexed { idx, gp ->
                val p = toScreen(gp, w, h)
                if (idx == 0) rPath.moveTo(p.x, p.y) else rPath.lineTo(p.x, p.y)
            }
            drawPath(
                path = rPath,
                color = ParkarColors.NavigationBlue,
                style = Stroke(width = 8f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }

        for (z in zones) {
            val pos = toScreen(z.location, w, h)
            val tone = classifyZonePinTone(z, selectedVehicle, reports, rulesEngine, availabilityEngine)
            val isSelected = z.id == selectedZoneId
            if (isSelected) {
                drawCircle(tone.color.copy(alpha = 0.25f), radius = 34f, center = pos)
            }
            drawCircle(Color.White, radius = if (isSelected) 19f else 15f, center = pos)
            drawCircle(tone.color, radius = if (isSelected) 15f else 12f, center = pos)
        }

        val uPos = toScreen(userLocation, w, h)
        drawCircle(ParkarColors.NavigationBlue.copy(alpha = 0.22f), radius = 32f, center = uPos)
        drawCircle(Color.White, radius = 14f, center = uPos)
        drawCircle(ParkarColors.NavigationBlue, radius = 10f, center = uPos)
    }
}
