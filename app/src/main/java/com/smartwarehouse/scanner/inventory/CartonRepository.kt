package com.smartwarehouse.scanner.inventory

import androidx.room.withTransaction
import com.smartwarehouse.scanner.database.*
import com.smartwarehouse.scanner.recognition.ParsedLabel
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CartonRepository @Inject constructor(
    private val db: SmartWarehouseDatabase,
    private val cartonDao: CartonDao,
    private val historyDao: AuditHistoryDao
) {
    suspend fun saveScannedCarton(zoneId: String, label: ParsedLabel): Result<CartonEntity> = runCatching {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val schemaVer = DataIntegrityManager.CURRENT_SCHEMA_VERSION
        val checksum = DataIntegrityManager.computeCartonChecksum(
            id, zoneId, label.materialCode, label.code, label.productName,
            label.specification, label.quantity, label.poNumber, label.lotNumber,
            label.date, label.supplier, label.barcodeValue, label.rawOcrText,
            CartonStatus.IN_STOCK, schemaVer, now, now
        )
        val carton = CartonEntity(
            recordId = id, zoneId = zoneId, materialCode = label.materialCode,
            code = label.code, productName = label.productName,
            specification = label.specification, quantity = label.quantity,
            poNumber = label.poNumber, lotNumber = label.lotNumber,
            date = label.date, supplier = label.supplier,
            barcodeValue = label.barcodeValue, rawOcrText = label.rawOcrText,
            status = CartonStatus.IN_STOCK, importedAt = now, exportedAt = null,
            schemaVersion = schemaVer, createdAt = now, updatedAt = now, dataChecksum = checksum
        )
        db.withTransaction {
            cartonDao.insertCarton(carton)
            val hid = UUID.randomUUID().toString()
            val summary = "Nhập thùng: ${label.materialCode.ifBlank { label.code.ifBlank { "Không rõ mã" } }}"
            val hSum = DataIntegrityManager.computeHistoryChecksum(hid, "CARTON", id, AuditAction.CREATE, summary, now, schemaVer)
            historyDao.insertHistory(AuditHistoryEntity(hid, "CARTON", id, zoneId, AuditAction.CREATE, summary, now, schemaVer, hSum))
        }
        carton
    }

    suspend fun deleteCarton(cartonId: String, zoneId: String) {
        val now = System.currentTimeMillis()
        val schemaVer = DataIntegrityManager.CURRENT_SCHEMA_VERSION
        db.withTransaction {
            cartonDao.deleteCartonsByIds(listOf(cartonId))
            val hid = UUID.randomUUID().toString()
            val summary = "Xóa nhanh thùng vừa quét ($cartonId)"
            val hSum = DataIntegrityManager.computeHistoryChecksum(hid, "CARTON", cartonId, AuditAction.DELETE, summary, now, schemaVer)
            historyDao.insertHistory(AuditHistoryEntity(hid, "CARTON", cartonId, zoneId, AuditAction.DELETE, summary, now, schemaVer, hSum))
        }
    }
}
