package com.parkar.ai.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.parkar.ai.BuildConfig
import com.parkar.ai.data.local.ParkarPreferencesStore
import com.parkar.ai.data.local.ParkarRoomDatabase
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * WorkManager offline queue synchronization (`ParkarSyncWorker.kt`).
 * Automatically pushes queued reports when device network connectivity returns.
 */
class ParkarSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(4500, TimeUnit.MILLISECONDS)
        .build()

    override suspend fun doWork(): Result {
        val dao = ParkarRoomDatabase.getInstance(applicationContext).parkarDao()
        val pending = dao.getUnsyncedReports()
        if (pending.isEmpty()) return Result.success()

        val prefs = runCatching { ParkarPreferencesStore(applicationContext).getSnapshot() }.getOrNull()
        val baseUrl = (inputData.getString("baseUrl") ?: prefs?.backendUrl ?: BuildConfig.PARKAR_API_BASE_URL).trimEnd('/')
        val jwt = prefs?.jwtToken.orEmpty()
        var allSynced = true

        for (item in pending) {
            try {
                val json = JSONObject().apply {
                    put("zone_id", item.zoneId)
                    put("report_type", item.reportKind)
                    put("vehicle_category", item.vehicleCode)
                    if (item.availableSpaces != null) put("reported_spaces", item.availableSpaces)
                    put("note", item.note)
                }
                val builder = Request.Builder()
                    .url("$baseUrl/api/v1/parking/report")
                    .post(json.toString().toRequestBody("application/json".toMediaType()))
                if (jwt.isNotBlank()) {
                    builder.header("Authorization", "Bearer $jwt")
                }
                client.newCall(builder.build()).execute().use { resp ->
                    if (resp.isSuccessful) {
                        dao.markReportSynced(item.id)
                    } else {
                        allSynced = false
                    }
                }
            } catch (_: Exception) {
                allSynced = false
            }
        }

        return if (allSynced) Result.success() else Result.retry()
    }
}
