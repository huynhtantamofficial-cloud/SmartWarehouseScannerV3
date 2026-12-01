package com.smartwarehouse.scanner.inventory

import android.content.Context
import androidx.room.withTransaction
import com.smartwarehouse.scanner.database.*
import com.smartwarehouse.scanner.recognition.ParsedLabel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CartonRepository @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val db: SmartWarehouseDatabase,
    private val cartonDao: CartonDao,
    private val zoneDao: WarehouseZoneDao,
    private val historyDao: AuditHistoryDao
) {
    fun observeCartonsByZone(zoneId: String): Flow<List<CartonEntity>> = cartonDao.observeCartonsByZone(zoneId)
    fun searchGlobal(query: String): Flow<List<CartonWithZone>> = cartonDao.searchAllCartons(query.trim())
    fun observeHistory(): Flow<List<AuditHistoryEntity>> = historyDao.observeRecentHistory()
    suspend fun getZoneName(zoneId: String): String = zoneDao.getZoneById(zoneId)?.name ?: "Khu vực"

    suspend fun findExistingMatchesForTargets(targets: List<String>): Map<String, String> {
        if (targets.isEmpty()) return emptyMap()
        val allActive = cartonDao.getAllCartonsOnce().filter { it.status != CartonStatus.DELETED }
        val zoneCache = mutableMapOf<String, String>()
        val result = mutableMapOf<String, String>()
        for (t in targets) {
            val hit = allActive.firstOrNull { CartonDeduplicator.matchesTargetCodeInCarton(t, it) }
            if (hit != null) {
                val zName = zoneCache.getOrPut(hit.zoneId) { getZoneName(hit.zoneId) }
                val st = if (hit.status == CartonStatus.IN_STOCK) "Đang lưu" else "Đã xuất"
                result[t] = "$zName ($st)"
            }
        }
        return result
    }

    suspend fun inspectLabelInWarehouse(label: ParsedLabel): ScanInventoryCheck {
        val allActive = cartonDao.getAllCartonsOnce().filter { it.status != CartonStatus.DELETED }
        val family = allActive.filter { CartonDeduplicator.isSameMaterialFamily(label, it) }
        val exactDups = family.filter { CartonDeduplicator.isLabelDuplicateOfCarton(label, it) }
            .sortedByDescending { it.importedAt }

        val inStock = family.count { it.status == CartonStatus.IN_STOCK }
        val exported = family.count { it.status == CartonStatus.EXPORTED }
        val zoneNames = family.map { it.zoneId }.distinct().map { getZoneName(it) }.joinToString(", ")

        return ScanInventoryCheck(
            matchingMaterialCartons = family,
            exactDuplicateCartons = exactDups,
            inStockCount = inStock,
            exportedCount = exported,
            zoneSummary = zoneNames
        )
    }

    suspend fun autoDeduplicateZone(zoneId: String): DuplicatePlan {
        val zoneCartons = cartonDao.getAllCartonsOnce()
            .filter { it.zoneId == zoneId && it.status != CartonStatus.DELETED }
        val plan = CartonDeduplicator.buildDeduplicatePlan(zoneCartons) { id ->
            val f = LabelImageStore.imageFile(appContext, id)
            if (f.exists()) f.length() else 0L
        }
        if (plan.duplicateCount > 0) {
            plan.mergedWinners.forEach { updateCarton(it) }
            deleteMultiple(plan.idsToDelete, zoneId)
            withContext(Dispatchers.IO) {
                plan.idsToDelete.forEach { LabelImageStore.imageFile(appContext, it).delete() }
            }
        }
        return plan
    }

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
