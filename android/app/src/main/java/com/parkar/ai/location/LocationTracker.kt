package com.parkar.ai.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.parkar.ai.domain.model.GeoPoint
import com.parkar.ai.domain.model.LocationTelemetry
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class LocationTrackingMode {
    BALANCED_IDLE,
    ACTIVE_NAVIGATION,
}

/**
 * Battery-Aware Live GPS & Fused Location Tracker (`LocationTracker.kt`).
 * - Uses Play Services FusedLocationProviderClient + Android LocationManager fallback.
 * - Adjusts frequency dynamically: balanced (~6-8s / 8m) when browsing vs (~2.5s / 2m) during active navigation.
 * - Never hardcodes user GPS position.
 */
class LocationTracker(
    private val context: Context? = null,
    private val onLocationChangedCallback: ((LocationTelemetry) -> Unit)? = null,
) : LocationListener {

    private val locationManager: LocationManager? =
        context?.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val fusedClient: FusedLocationProviderClient? =
        context?.let { runCatching { LocationServices.getFusedLocationProviderClient(it) }.getOrNull() }

    private var active = false
    private var trackingMode = LocationTrackingMode.BALANCED_IDLE

    private var state = LocationTelemetry(
        lat = null,
        lng = null,
        altitudeMeters = null,
        accuracyMeters = null,
        speedMetersPerSec = 0f,
        hasFinePermission = hasFinePermission(),
        hasCoarsePermission = hasCoarsePermission(),
        hasLiveFix = false,
        updatedAtMs = 0L,
    )

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { applyAndroidLocation(it) }
        }
    }

    fun hasFinePermission(): Boolean {
        val ctx = context ?: return false
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    fun hasCoarsePermission(): Boolean {
        val ctx = context ?: return false
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    fun setTrackingMode(mode: LocationTrackingMode) {
        if (trackingMode != mode) {
            trackingMode = mode
            if (active) {
                startUpdates(forceRestart = true)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startUpdates(forceRestart: Boolean = false) {
        val fine = hasFinePermission()
        val coarse = hasCoarsePermission()
        state = state.copy(hasFinePermission = fine, hasCoarsePermission = coarse)

        if (!fine && !coarse) {
            emit(state)
            return
        }
        if (active && !forceRestart) return

        stopUpdates()

        val intervalMs = if (trackingMode == LocationTrackingMode.ACTIVE_NAVIGATION) 2500L else 7000L
        val minDistM = if (trackingMode == LocationTrackingMode.ACTIVE_NAVIGATION) 2f else 8f
        val priority = if (trackingMode == LocationTrackingMode.ACTIVE_NAVIGATION && fine) {
            Priority.PRIORITY_HIGH_ACCURACY
        } else {
            Priority.PRIORITY_BALANCED_POWER_ACCURACY
        }

        try {
            fusedClient?.lastLocation?.addOnSuccessListener { loc ->
                if (loc != null) applyAndroidLocation(loc)
            }
            val req = LocationRequest.Builder(priority, intervalMs)
                .setMinUpdateDistanceMeters(minDistM)
                .setMinUpdateIntervalMillis(intervalMs / 2)
                .build()
            fusedClient?.requestLocationUpdates(req, fusedCallback, Looper.getMainLooper())
        } catch (_: Exception) {
        }

        val lm = locationManager
        if (lm != null) {
            try {
                val fusedLast = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching { lm.getLastKnownLocation(LocationManager.FUSED_PROVIDER) }.getOrNull()
                } else null
                val gpsLast = if (fine) runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull() else null
                val netLast = runCatching { lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
                listOfNotNull(fusedLast, gpsLast, netLast).maxByOrNull { it.time }?.let { applyAndroidLocation(it) }

                if (fine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, intervalMs, minDistM, this)
                }
                if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, intervalMs + 1500L, minDistM + 3f, this)
                }
            } catch (_: Exception) {
            }
        }
        active = true
    }

    fun setManualLocation(point: GeoPoint) {
        emit(
            state.copy(
                lat = point.lat,
                lng = point.lng,
                accuracyMeters = null,
                speedMetersPerSec = 0f,
                hasLiveFix = false,
                isManualLocation = true,
                updatedAtMs = System.currentTimeMillis(),
            )
        )
    }

    fun stopUpdates() {
        try {
            fusedClient?.removeLocationUpdates(fusedCallback)
        } catch (_: Exception) {
        }
        try {
            locationManager?.removeUpdates(this)
        } catch (_: Exception) {
        }
        active = false
    }

    override fun onLocationChanged(location: Location) {
        applyAndroidLocation(location)
    }

    @Deprecated("Deprecated in Android API")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    private fun applyAndroidLocation(loc: Location) {
        emit(
            state.copy(
                lat = loc.latitude,
                lng = loc.longitude,
                altitudeMeters = if (loc.hasAltitude()) loc.altitude else null,
                accuracyMeters = if (loc.hasAccuracy()) loc.accuracy else null,
                speedMetersPerSec = if (loc.hasSpeed()) loc.speed else 0f,
                hasFinePermission = hasFinePermission(),
                hasCoarsePermission = hasCoarsePermission(),
                hasLiveFix = true,
                isManualLocation = false,
                updatedAtMs = System.currentTimeMillis(),
            )
        )
    }

    private fun emit(next: LocationTelemetry) {
        state = next
        onLocationChangedCallback?.invoke(next)
    }

    companion object {
        fun haversineMeters(a: GeoPoint, b: GeoPoint): Double {
            val r = 6371000.0
            val dLat = Math.toRadians(b.lat - a.lat)
            val dLng = Math.toRadians(b.lng - a.lng)
            val h = sin(dLat / 2).pow(2.0) +
                cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLng / 2).pow(2.0)
            return 2.0 * r * asin(sqrt(h))
        }

        fun initialBearingDeg(from: GeoPoint, to: GeoPoint): Float {
            val phi1 = Math.toRadians(from.lat)
            val phi2 = Math.toRadians(to.lat)
            val dLambda = Math.toRadians(to.lng - from.lng)
            val y = sin(dLambda) * cos(phi2)
            val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLambda)
            return ((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0).toFloat()
        }
    }
}
