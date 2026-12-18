package com.parkar.ai.config

import com.parkar.ai.BuildConfig

/**
 * Client-side configuration (`AIProviderConfig.kt`) — NEVER contains cloud AI secrets or Google Routes server keys.
 * All AI & Routes keys live strictly in backend `.env`, while `MAPS_ANDROID_API_KEY` is injected only via
 * gitignored `android/secrets.properties` via the Secrets Gradle Plugin.
 */
object AIProviderConfig {
    const val VISION_ANALYZE_PATH = "api/v1/vision/analyze"
    const val VISION_SIGNS_PATH = "api/v1/vision/signs"
    const val PREDICTIONS_PATH = "api/v1/predictions/{id}"
    const val CONFIGURATION_PATH = "api/v1/configuration"

    const val IMAGE_UPLOAD_MAX_DIMENSION_PX = 1024
    const val IMAGE_UPLOAD_JPEG_QUALITY = 78
    const val REQUEST_TIMEOUT_SECONDS = 18L

    fun hasAndroidMapsKey(): Boolean {
        return try {
            val field = BuildConfig::class.java.getDeclaredField("MAPS_ANDROID_API_KEY")
            val valStr = (field.get(null) as? String)?.trim().orEmpty()
            valStr.isNotEmpty() &&
                !valStr.equals("UNCONFIGURED", ignoreCase = true) &&
                !valStr.startsWith("replace_", ignoreCase = true)
        } catch (_: Exception) {
            false
        }
    }
}

data class AIConfiguration(
    val backendAiConfigured: Boolean = false,
    val aiProvider: String = "gemini",
    val modelVersion: String = "gemini-3.5-flash-lite",
    val aiAuthValid: Boolean? = null,
    val statusDetail: String = "Checking backend AI capability...",
    val googleRoutesConfigured: Boolean = false,
    val osrmConfigured: Boolean = false,
    val androidMapsKeyConfigured: Boolean = AIProviderConfig.hasAndroidMapsKey(),
)
