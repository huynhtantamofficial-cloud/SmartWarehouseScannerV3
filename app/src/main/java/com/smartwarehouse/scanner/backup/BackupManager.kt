package com.smartwarehouse.scanner.backup

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.room.withTransaction
import com.smartwarehouse.scanner.database.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class BackupZoneDto(
    val recordId: String, val name: String, val description: String,
    val schemaVersion: Int, val createdAt: Long, val updatedAt: Long, val dataChecksum: String
)

@Serializable
data class BackupCartonDto(
    val recordId: String, val zoneId: String, val materialCode: String, val code: String,
    val productName: String, val specification: String, val quantity: String, val poNumber: String,
    val lotNumber: String, val date: String, val supplier: String, val barcodeValue: String,
    val rawOcrText: String, val status: String, val importedAt: Long, val exportedAt: Long?,
    val schemaVersion: Int, val createdAt: Long, val updatedAt: Long, val dataChecksum: String
)

@Serializable
data class BackupHistoryDto(
    val recordId: String, val entityType: String, val entityId: String, val zoneId: String?,
    val action: String, val summary: String, val timestamp: Long,
    val schemaVersion: Int, val dataChecksum: String
)

@Serializable
data class WarehouseBackupEnvelope(
    val backupFormatVersion: Int = 1,
    val schemaVersion: Int = DataIntegrityManager.CURRENT_SCHEMA_VERSION,
    val exportedAt: Long,
    val zones: List<BackupZoneDto>,
    val cartons: List<BackupCartonDto>,
    val history: List<BackupHistoryDto>,
    val payloadChecksum: String
)

@Singleton
class BackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: SmartWarehouseDatabase,
    private val zoneDao: WarehouseZoneDao,
    private val cartonDao: CartonDao,
    private val historyDao: AuditHistoryDao
) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    private val prefs = context.getSharedPreferences("backup_meta", Context.MODE_PRIVATE)

    fun getLastBackupTime(): Long = prefs.getLong("last_backup_at", 0L)

    suspend fun createBackupJson(): String {
        val now = System.currentTimeMillis()
        val zones = zoneDao.getAllZonesOnce().map {
            BackupZoneDto(it.recordId, it.name, it.description, it.schemaVersion, it.createdAt, it.updatedAt, it.dataChecksum)
        }
        val cartons = cartonDao.getAllCartonsOnce().map {
            BackupCartonDto(
                it.recordId, it.zoneId, it.materialCode, it.code, it.productName,
                it.specification, it.quantity, it.poNumber, it.lotNumber, it.date,
                it.supplier, it.barcodeValue, it.rawOcrText, it.status, it.importedAt,
                it.exportedAt, it.schemaVersion, it.createdAt, it.updatedAt, it.dataChecksum
            )
        }
        val history = historyDao.getAllHistoryOnce().map {
            BackupHistoryDto(it.recordId, it.entityType, it.entityId, it.zoneId, it.action, it.summary, it.timestamp, it.schemaVersion, it.dataChecksum)
        }
        val checksum = DataIntegrityManager.sha256("${zones.size}\vert{}${cartons.size}|${history.size}\vert{}$now")
        val envelope = WarehouseBackupEnvelope(
            exportedAt = now, zones = zones, cartons = cartons, history = history, payloadChecksum = checksum
        )
        prefs.edit().putLong("last_backup_at", now).apply()
        return json.encodeToString(envelope)
    }

    suspend fun exportToShareableUri(): Uri {
        val content = createBackupJson()
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "warehouse_backup_v3_${System.currentTimeMillis()}.json")
        file.writeText(content)
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    fun validateBackup(rawJson: String): Result<WarehouseBackupEnvelope> = runCatching {
        val env = json.decodeFromString<WarehouseBackupEnvelope>(rawJson)
        val expected = DataIntegrityManager.sha256("${env.zones.size}\vert{}${env.cartons.size}|${env.history.size}\vert{}${env.exportedAt}")
        require(env.payloadChecksum == expected) { "File backup bị hỏng hoặc đã bị chỉnh sửa (sai Checksum)" }
        require(env.schemaVersion <= DataIntegrityManager.CURRENT_SCHEMA_VERSION) { "Phiên bản backup mới hơn ứng dụng hiện tại" }
        env
    }

    suspend fun restoreFromEnvelope(env: WarehouseBackupEnvelope): Result<Unit> = runCatching {
        db.withTransaction {
            db.clearAllTables()
            env.zones.forEach { z ->
                zoneDao.insertZone(WarehouseZoneEntity(z.recordId, z.name, z.description, z.schemaVersion, z.createdAt, z.updatedAt, z.dataChecksum))
            }
            env.cartons.forEach { c ->
                cartonDao.insertCarton(CartonEntity(
                    c.recordId, c.zoneId, c.materialCode, c.code, c.productName,
                    c.specification, c.quantity, c.poNumber, c.lotNumber, c.date,
                    c.supplier, c.barcodeValue, c.rawOcrText, c.status, c.importedAt,
                    c.exportedAt, c.schemaVersion, c.createdAt, c.updatedAt, c.dataChecksum
                ))
            }
            env.history.forEach { h ->
                historyDao.insertHistory(AuditHistoryEntity(h.recordId, h.entityType, h.entityId, h.zoneId, h.action, h.summary, h.timestamp, h.schemaVersion, h.dataChecksum))
            }
        }
    }
}
