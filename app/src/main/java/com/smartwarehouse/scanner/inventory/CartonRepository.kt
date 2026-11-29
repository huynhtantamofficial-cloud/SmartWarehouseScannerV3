package com.smartwarehouse.scanner.inventory

import androidx.room.withTransaction
import com.smartwarehouse.scanner.database.*
import com.smartwarehouse.scanner.recognition.ParsedLabel
import kotlinx.coroutines.flow.Flow
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CartonRepository @Inject constructor(
    private val db: SmartWarehouseDatabase,
    private val cartonDao: CartonDao,
    private val zoneDao: WarehouseZoneDao,
    private val historyDao: AuditHistoryDao
) {
    fun observeCartonsByZone(zoneId: String): Flow<List<CartonEntity>> = cartonDao.observeCartonsByZone(zoneId)
    fun searchGlobal(query: String): Flow<List<CartonWithZone>> = cartonDao.searchAllCartons(query.trim())
    fun observeHistory(): Flow<List<AuditHistoryEntity>> = historyDao.observeRecentHistory()
    suspend fun getZoneName(zoneId: String): String = zoneDao.getZoneById(zoneId)?.name ?: "Khu vực"

    suspend fun saveScannedCarton(zoneId: String, label: ParsedLabel): Result<CartonEntity> = runCatching {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val ver = DataIntegrityManager.CURRENT_SCHEMA_VERSION
        val sum = DataIntegrityManager.computeCartonChecksum(
            id, zoneId, label.materialCode, label.code, label.productName,
            label.specification, label.quantity, label.poNumber, label.lotNumber,
            label.date, label.supplier, label.barcodeValue, label.rawOcrText,
            CartonStatus.IN_STOCK, ver, now, now
        )
        val carton = CartonEntity(
            id, zoneId, label.materialCode, label.code, label.productName,
            label.specification, label.quantity, label.poNumber, label.lotNumber,
            label.date, label.supplier, label.barcodeValue, label.rawOcrText,
            CartonStatus.IN_STOCK, now, null, ver, now, now, sum
        )
        db.withTransaction {
            cartonDao.insertCarton(carton)
            log("CARTON", id, zoneId, AuditAction.CREATE, "Nhập thùng: ${displayCode(carton)}", now)
        }
        carton
    }

    suspend fun updateCarton(edited: CartonEntity): Result<Unit> = runCatching {
        val now = System.currentTimeMillis()
        val sum = DataIntegrityManager.computeCartonChecksum(
            edited.recordId, edited.zoneId, edited.materialCode, edited.code,
            edited.productName, edited.specification, edited.quantity, edited.poNumber,
            edited.lotNumber, edited.date, edited.supplier, edited.barcodeValue,
            edited.rawOcrText, edited.status, edited.schemaVersion, edited.createdAt, now
        )
        val updated = edited.copy(updatedAt = now, dataChecksum = sum)
        db.withTransaction {
            cartonDao.updateCarton(updated)
            log("CARTON", updated.recordId, updated.zoneId, AuditAction.UPDATE, "Sửa thùng: ${displayCode(updated)}", now)
        }
    }

    suspend fun markExported(cartonId: String): Result<Unit> = changeStatus(cartonId, CartonStatus.EXPORTED, AuditAction.EXPORT, "Xuất kho")
    suspend fun restoreToStock(cartonId: String): Result<Unit> = changeStatus(cartonId, CartonStatus.IN_STOCK, AuditAction.RESTORE, "Khôi phục tồn kho")

    private suspend fun changeStatus(cartonId: String, newStatus: String, action: String, label: String): Result<Unit> = runCatching {
        val existing = cartonDao.getCartonById(cartonId) ?: return@runCatching
        val now = System.currentTimeMillis()
        val expAt = if (newStatus == CartonStatus.EXPORTED) now else null
        val sum = DataIntegrityManager.computeCartonChecksum(
            existing.recordId, existing.zoneId, existing.materialCode, existing.code,
            existing.productName, existing.specification, existing.quantity, existing.poNumber,
            existing.lotNumber, existing.date, existing.supplier, existing.barcodeValue,
            existing.rawOcrText, newStatus, existing.schemaVersion, existing.createdAt, now
        )
        val updated = existing.copy(status = newStatus, exportedAt = expAt, updatedAt = now, dataChecksum = sum)
        db.withTransaction {
            cartonDao.updateCarton(updated)
            log("CARTON", cartonId, existing.zoneId, action, "$label:${displayCode(existing)}", now)
        }
    }

    suspend fun deleteCarton(cartonId: String, zoneId: String) = deleteMultiple(listOf(cartonId), zoneId)

    suspend fun deleteMultiple(ids: List<String>, zoneId: String?) {
        if (ids.isEmpty()) return
        val now = System.currentTimeMillis()
        db.withTransaction {
            for (id in ids) {
                val c = cartonDao.getCartonById(id) ?: continue
                val sum = DataIntegrityManager.computeCartonChecksum(
                    c.recordId, c.zoneId, c.materialCode, c.code, c.productName,
                    c.specification, c.quantity, c.poNumber, c.lotNumber, c.date,
                    c.supplier, c.barcodeValue, c.rawOcrText, CartonStatus.DELETED,
                    c.schemaVersion, c.createdAt, now
                )
                cartonDao.updateCarton(c.copy(status = CartonStatus.DELETED, updatedAt = now, dataChecksum = sum))
                log("CARTON", id, zoneId ?: c.zoneId, AuditAction.DELETE, "Xóa thùng: ${displayCode(c)}", now)
            }
        }
    }

    private fun displayCode(c: CartonEntity) = c.materialCode.ifBlank { c.code.ifBlank { c.barcodeValue.ifBlank { c.recordId.take(8) } } }

    private suspend fun log(type: String, entityId: String, zoneId: String?, action: String, summary: String, ts: Long) {
        val hid = UUID.randomUUID().toString()
        val ver = DataIntegrityManager.CURRENT_SCHEMA_VERSION
        val sum = DataIntegrityManager.computeHistoryChecksum(hid, type, entityId, action, summary, ts, ver)
        historyDao.insertHistory(AuditHistoryEntity(hid, type, entityId, zoneId, action, summary, ts, ver, sum))
    }
}
