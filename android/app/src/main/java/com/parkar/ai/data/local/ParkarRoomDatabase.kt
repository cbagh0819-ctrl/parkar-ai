package com.parkar.ai.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

@Entity(tableName = "cached_zones")
data class CachedZoneEntity(
    @PrimaryKey val id: String,
    val entranceId: String,
    val cityId: String,
    val corridor: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    val entranceLat: Double,
    val entranceLng: Double,
    val entranceHeadingDeg: Float,
    val totalCapacity: Int?,
    val reportedAvailable: Int,
    val reportedOccupied: Int,
    val lastReportTsMs: Long?,
    val dataSource: String,
    val allowedVehiclesCsv: String,
    val isLegallyVerified: Boolean,
    val isExplicitNoParking: Boolean,
    val isBlocked: Boolean,
    val permittedStartHour: Int,
    val permittedEndHour: Int,
    val restrictions: String,
    val authoritySource: String,
    val feeLabel: String,
    val isDemoFixture: Boolean,
)

@Entity(tableName = "queued_reports")
data class QueuedReportEntity(
    @PrimaryKey val id: String,
    val zoneId: String,
    val reporterType: String,
    val reportKind: String,
    val vehicleCode: String,
    val availableSpaces: Int?,
    val note: String,
    val photoLocalPath: String?,
    val createdAtMs: Long,
    val synced: Boolean = false,
)

@Entity(tableName = "parking_sessions")
data class ParkingSessionEntity(
    @PrimaryKey val id: String,
    val zoneId: String,
    val zoneName: String,
    val corridor: String,
    val vehicleCode: String,
    val entryTimeMs: Long,
    val exitTimeMs: Long?,
    val durationMinutes: Int,
    val legalityStatus: String,
    val status: String, // ACTIVE or COMPLETED
)

@Dao
interface ParkarDao {
    @Query("SELECT * FROM cached_zones")
    suspend fun getAllCachedZones(): List<CachedZoneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertZones(zones: List<CachedZoneEntity>)

    @Query("SELECT * FROM queued_reports WHERE synced = 0")
    suspend fun getUnsyncedReports(): List<QueuedReportEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQueuedReport(entity: QueuedReportEntity)

    @Query("UPDATE queued_reports SET synced = 1 WHERE id = :id")
    suspend fun markReportSynced(id: String)

    @Query("SELECT * FROM parking_sessions ORDER BY entryTimeMs DESC LIMIT 100")
    suspend fun getSessions(): List<ParkingSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(item: ParkingSessionEntity)

    @Query("DELETE FROM parking_sessions WHERE id = :id")
    suspend fun deleteSessionById(id: String)

    @Query("DELETE FROM cached_zones")
    suspend fun clearZones()

    @Query("DELETE FROM queued_reports")
    suspend fun clearReports()

    @Query("DELETE FROM parking_sessions")
    suspend fun clearSessions()
}

@Database(
    entities = [CachedZoneEntity::class, QueuedReportEntity::class, ParkingSessionEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class ParkarRoomDatabase : RoomDatabase() {
    abstract fun parkarDao(): ParkarDao

    companion object {
        @Volatile
        private var INSTANCE: ParkarRoomDatabase? = null

        fun getInstance(context: Context): ParkarRoomDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ParkarRoomDatabase::class.java,
                    "parkar_ai_local.db",
                ).fallbackToDestructiveMigration(true).build().also { INSTANCE = it }
            }
        }
    }
}
