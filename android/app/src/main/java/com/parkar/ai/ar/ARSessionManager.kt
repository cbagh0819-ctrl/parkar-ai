package com.parkar.ai.ar

import android.app.Activity
import android.content.Context
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Frame
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.parkar.ai.domain.model.ArAvailabilityStatus
import com.parkar.ai.domain.model.ArTrackingStatus

/**
 * Standard Google ARCore session & compatibility manager (`ARSessionManager.kt`).
 * Never uses AI/ML models; owns camera session exclusively while AR mode is active.
 */
class ARSessionManager(private val context: Context) {
    private var session: Session? = null
    private var installRequested = false

    fun checkCompatibility(): ArAvailabilityStatus {
        return try {
            val availability = ArCoreApk.getInstance().checkAvailability(context)
            when {
                availability == ArCoreApk.Availability.SUPPORTED_INSTALLED -> ArAvailabilityStatus.SUPPORTED_INSTALLED
                availability.isSupported -> ArAvailabilityStatus.SUPPORTED_NEEDS_INSTALL
                else -> ArAvailabilityStatus.UNSUPPORTED_DEVICE
            }
        } catch (_: Exception) {
            ArAvailabilityStatus.UNSUPPORTED_DEVICE
        }
    }

    fun getSession(): Session? = session

    fun resumeSession(activity: Activity): ArTrackingStatus {
        val compat = checkCompatibility()
        if (compat == ArAvailabilityStatus.UNSUPPORTED_DEVICE) {
            return ArTrackingStatus(
                availability = compat,
                isSessionRunning = false,
                trackingConfidenceLabel = "UNSUPPORTED",
                isTrackingGood = false,
                anchorPlaced = false,
                statusDetail = "ARCore unsupported — Map & Compass fallback active.",
            )
        }

        return try {
            if (session == null) {
                val installStatus = ArCoreApk.getInstance().requestInstall(activity, !installRequested)
                if (installStatus == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                    installRequested = true
                    return ArTrackingStatus(
                        availability = ArAvailabilityStatus.SUPPORTED_NEEDS_INSTALL,
                        isSessionRunning = false,
                        trackingConfidenceLabel = "INSTALL_REQUESTED",
                        isTrackingGood = false,
                        anchorPlaced = false,
                        statusDetail = "Google Play Services for AR installation needed.",
                    )
                }
                val created = Session(context)
                val cfg = Config(created).apply {
                    focusMode = Config.FocusMode.AUTO
                    updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                }
                created.configure(cfg)
                session = created
            }

            session?.resume()
            evaluateTracking(anchorPlaced = false)
        } catch (e: Exception) {
            closeSession()
            ArTrackingStatus(
                availability = ArAvailabilityStatus.UNSUPPORTED_DEVICE,
                isSessionRunning = false,
                trackingConfidenceLabel = "FALLBACK_MAP",
                isTrackingGood = false,
                anchorPlaced = false,
                statusDetail = "ARCore unavailable (${e.message ?: "init error"}). Map fallback active.",
            )
        }
    }

    fun updateFrame(): Frame? {
        return try {
            session?.update()
        } catch (_: Exception) {
            null
        }
    }

    fun evaluateTracking(anchorPlaced: Boolean): ArTrackingStatus {
        val active = session ?: return ArTrackingStatus(
            availability = checkCompatibility(),
            isSessionRunning = false,
            trackingConfidenceLabel = "STOPPED",
            isTrackingGood = false,
            anchorPlaced = false,
            statusDetail = "AR session inactive.",
        )

        return try {
            val frame = active.update()
            val cam = frame.camera
            val isGood = cam.trackingState == TrackingState.TRACKING
            val label = when (cam.trackingState) {
                TrackingState.TRACKING -> "TRACKING"
                TrackingState.PAUSED -> "PAUSED (${cam.trackingFailureReason.name})"
                TrackingState.STOPPED -> "STOPPED"
            }
            ArTrackingStatus(
                availability = ArAvailabilityStatus.SUPPORTED_INSTALLED,
                isSessionRunning = true,
                trackingConfidenceLabel = label,
                isTrackingGood = isGood,
                anchorPlaced = anchorPlaced,
                statusDetail = if (isGood) "ARCore tracking stable; geographic heading uses GPS + Compass." else "Low AR tracking quality — fallback guidance ready.",
            )
        } catch (e: Exception) {
            ArTrackingStatus(
                availability = checkCompatibility(),
                isSessionRunning = false,
                trackingConfidenceLabel = "TRACKING_ERROR",
                isTrackingGood = false,
                anchorPlaced = false,
                statusDetail = "ARCore tracking failed: ${e.message ?: "unknown"}",
            )
        }
    }

    fun pauseSession() {
        try {
            session?.pause()
        } catch (_: Exception) {
        }
    }

    fun closeSession() {
        try {
            session?.close()
        } catch (_: Exception) {
        }
        session = null
    }
}
