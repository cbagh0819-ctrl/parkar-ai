package com.parkar.ai.ar

import com.google.ar.core.Anchor
import com.google.ar.core.Frame
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState

/**
 * Manages local ARCore Anchor lifecycle (`AnchorManager.kt`).
 * Anchors local directional HUD 2.5m ahead along tracking space only when ARCore state is TRACKING.
 */
class AnchorManager {
    private var activeAnchor: Anchor? = null

    fun hasAnchor(): Boolean = activeAnchor?.trackingState == TrackingState.TRACKING

    fun placeForwardGuideAnchor(session: Session?, frame: Frame?): Boolean {
        if (session == null || frame == null) return false
        if (frame.camera.trackingState != TrackingState.TRACKING) return false
        return try {
            detachAnchor()
            val forwardPose = frame.camera.pose.compose(Pose.makeTranslation(0f, -0.35f, -2.5f))
            activeAnchor = session.createAnchor(forwardPose)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun detachAnchor() {
        try {
            activeAnchor?.detach()
        } catch (_: Exception) {
        }
        activeAnchor = null
    }
}
