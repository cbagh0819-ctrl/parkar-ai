package com.parkar.ai.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.parkar.ai.BuildConfig
import com.parkar.ai.domain.model.AppLanguage
import com.parkar.ai.domain.model.VehicleCategory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.parkarDataStore: DataStore<Preferences> by preferencesDataStore(name = "parkar_settings")

data class StoredPrefs(
    val onboardingCompleted: Boolean = false,
    val selectedVehicle: VehicleCategory = VehicleCategory.CAR,
    val language: AppLanguage = AppLanguage.EN,
    val userId: String = "usr_driver_1",
    val userName: String = "Driver User",
    val userEmail: String = "driver@parkar.local",
    val userRole: String = "DRIVER",
    val jwtToken: String = "",
    val backendUrl: String = BuildConfig.PARKAR_API_BASE_URL,
    val notificationsEnabled: Boolean = true,
    val offlineMapsSaved: Boolean = false,
    val activeSessionId: String = "",
    val activeZoneId: String = "",
    val activeZoneName: String = "",
    val activeEntryMs: Long = 0L,
)

/**
 * Jetpack DataStore persistence for onboarding state, vehicle choice, language (EN/HI/MR),
 * user profile, JWT token, active session, and notification settings.
 */
class ParkarPreferencesStore(private val context: Context) {

    private object Keys {
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val VEHICLE = stringPreferencesKey("selected_vehicle")
        val LANGUAGE = stringPreferencesKey("app_language")
        val USER_ID = stringPreferencesKey("user_id")
        val USER_NAME = stringPreferencesKey("user_name")
        val USER_EMAIL = stringPreferencesKey("user_email")
        val USER_ROLE = stringPreferencesKey("user_role")
        val JWT_TOKEN = stringPreferencesKey("jwt_token")
        val BACKEND_URL = stringPreferencesKey("backend_url")
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val OFFLINE_SAVED = booleanPreferencesKey("offline_maps_saved")
        val ACTIVE_SESSION_ID = stringPreferencesKey("active_session_id")
        val ACTIVE_ZONE_ID = stringPreferencesKey("active_zone_id")
        val ACTIVE_ZONE_NAME = stringPreferencesKey("active_zone_name")
        val ACTIVE_ENTRY_MS = longPreferencesKey("active_entry_ms")
    }

    val prefsFlow: Flow<StoredPrefs> = context.parkarDataStore.data.map { p ->
        StoredPrefs(
            onboardingCompleted = p[Keys.ONBOARDING_DONE] ?: false,
            selectedVehicle = runCatching { VehicleCategory.valueOf(p[Keys.VEHICLE] ?: "CAR") }.getOrDefault(VehicleCategory.CAR),
            language = runCatching { AppLanguage.valueOf(p[Keys.LANGUAGE] ?: "EN") }.getOrDefault(AppLanguage.EN),
            userId = p[Keys.USER_ID] ?: "usr_driver_1",
            userName = p[Keys.USER_NAME] ?: "Driver User",
            userEmail = p[Keys.USER_EMAIL] ?: "driver@parkar.local",
            userRole = p[Keys.USER_ROLE] ?: "DRIVER",
            jwtToken = p[Keys.JWT_TOKEN] ?: "",
            backendUrl = p[Keys.BACKEND_URL] ?: BuildConfig.PARKAR_API_BASE_URL,
            notificationsEnabled = p[Keys.NOTIFICATIONS] ?: true,
            offlineMapsSaved = p[Keys.OFFLINE_SAVED] ?: false,
            activeSessionId = p[Keys.ACTIVE_SESSION_ID] ?: "",
            activeZoneId = p[Keys.ACTIVE_ZONE_ID] ?: "",
            activeZoneName = p[Keys.ACTIVE_ZONE_NAME] ?: "",
            activeEntryMs = p[Keys.ACTIVE_ENTRY_MS] ?: 0L,
        )
    }

    suspend fun getSnapshot(): StoredPrefs = prefsFlow.first()

    suspend fun setOnboardingDone(done: Boolean) {
        context.parkarDataStore.edit { it[Keys.ONBOARDING_DONE] = done }
    }

    suspend fun setVehicle(v: VehicleCategory) {
        context.parkarDataStore.edit { it[Keys.VEHICLE] = v.name }
    }

    suspend fun setLanguage(lang: AppLanguage) {
        context.parkarDataStore.edit { it[Keys.LANGUAGE] = lang.name }
    }

    suspend fun setAuthSession(token: String, id: String, name: String, email: String, role: String) {
        context.parkarDataStore.edit {
            it[Keys.JWT_TOKEN] = token
            it[Keys.USER_ID] = id
            it[Keys.USER_NAME] = name
            it[Keys.USER_EMAIL] = email
            it[Keys.USER_ROLE] = role
        }
    }

    suspend fun updateProfile(name: String) {
        context.parkarDataStore.edit { it[Keys.USER_NAME] = name }
    }

    suspend fun clearAuth() {
        context.parkarDataStore.edit {
            it[Keys.JWT_TOKEN] = ""
            it[Keys.USER_ID] = "local_driver"
            it[Keys.USER_NAME] = "Guest Driver"
            it[Keys.USER_EMAIL] = "guest@parkar.local"
            it[Keys.USER_ROLE] = "DRIVER"
        }
    }

    suspend fun setBackendUrl(url: String) {
        context.parkarDataStore.edit { it[Keys.BACKEND_URL] = url.trim() }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.parkarDataStore.edit { it[Keys.NOTIFICATIONS] = enabled }
    }

    suspend fun setOfflineMapsSaved(saved: Boolean) {
        context.parkarDataStore.edit { it[Keys.OFFLINE_SAVED] = saved }
    }

    suspend fun setActiveSession(sessionId: String, zoneId: String, zoneName: String, entryMs: Long) {
        context.parkarDataStore.edit {
            it[Keys.ACTIVE_SESSION_ID] = sessionId
            it[Keys.ACTIVE_ZONE_ID] = zoneId
            it[Keys.ACTIVE_ZONE_NAME] = zoneName
            it[Keys.ACTIVE_ENTRY_MS] = entryMs
        }
    }

    suspend fun clearActiveSession() {
        setActiveSession("", "", "", 0L)
    }
}
