package com.smartwarehouse.scanner.warehouse

import androidx.room.withTransaction
import com.smartwarehouse.scanner.database.AuditAction
import com.smartwarehouse.scanner.database.AuditHistoryDao
import com.smartwarehouse.scanner.database.AuditHistoryEntity
import com.smartwarehouse.scanner.database.DataIntegrityManager
import com.smartwarehouse.scanner.database.SmartWarehouseDatabase
import com.smartwarehouse.scanner.database.WarehouseZoneDao
import com.smartwarehouse.scanner.database.WarehouseZoneEntity
import com.smartwarehouse.scanner.database.ZoneWithStats
import kotlinx.coroutines.flow.Flow
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WarehouseRepository @Inject constructor(
    private val db: SmartWarehouseDatabase,
    private val zoneDao: WarehouseZoneDao,
    private val historyDao: AuditHistoryDao
) {
    fun observeZones(query: String): Flow<List<ZoneWithStats>> = zoneDao.observeZonesWithStats(query)

    suspend fun createZone(name: String, description: String = ""): Result<WarehouseZoneEntity> = runCatching {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "Tên khu vực không được để trống" }
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val schemaVer = DataIntegrityManager.CURRENT_SCHEMA_VERSION
        val checksum = DataIntegrityManager.computeZoneChecksum(id, cleanName, description.trim(), schemaVer, now, now)
        val zone = WarehouseZoneEntity(id, cleanName, description.trim(), schemaVer, now, now, checksum)
        db.withTransaction {
            zoneDao.insertZone(zone)
            logHistory("ZONE", id, id, AuditAction.CREATE, "Tạo khu vực: $cleanName", now)
        }
        zone
    }

    suspend fun updateZone(zoneId: String, newName: String, newDescription: String): Result<Unit> = runCatching {
        val cleanName = newName.trim()
        require(cleanName.isNotEmpty()) { "Tên khu vực không được để trống" }
        val existing = zoneDao.getZoneById(zoneId) ?: error("Không tìm thấy khu vực")
        val now = System.currentTimeMillis()
        val checksum = DataIntegrityManager.computeZoneChecksum(
            existing.recordId, cleanName, newDescription.trim(),
            existing.schemaVersion, existing.createdAt, now
        )
        val updated = existing.copy(name = cleanName, description = newDescription.trim(), updatedAt = now, dataChecksum = checksum)
        db.withTransaction {
            zoneDao.updateZone(updated)
            logHistory("ZONE", zoneId, zoneId, AuditAction.UPDATE, "Đổi tên: ${existing.name} ->$cleanName", now)
        }
    }

    suspend fun deleteZone(zoneId: String): Result<Unit> = runCatching {
        val existing = zoneDao.getZoneById(zoneId) ?: return@runCatching
        val now = System.currentTimeMillis()
        db.withTransaction {
            zoneDao.deleteZoneById(zoneId)
            logHistory("ZONE", zoneId, zoneId, AuditAction.DELETE, "Xóa khu vực: ${existing.name}", now)
        }
    }

    private suspend fun logHistory(
        entityType: String, entityId: String, zoneId: String?,
        action: String, summary: String, timestamp: Long
    ) {
        val id = UUID.randomUUID().toString()
        val schemaVer = DataIntegrityManager.CURRENT_SCHEMA_VERSION
        val checksum = DataIntegrityManager.computeHistoryChecksum(id, entityType, entityId, action, summary, timestamp, schemaVer)
        historyDao.insertHistory(AuditHistoryEntity(id, entityType, entityId, zoneId, action, summary, timestamp, schemaVer, checksum))
    }
}
