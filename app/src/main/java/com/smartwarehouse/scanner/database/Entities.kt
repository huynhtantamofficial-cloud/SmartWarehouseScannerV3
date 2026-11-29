package com.smartwarehouse.scanner.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

object CartonStatus {
    const val IN_STOCK = "IN_STOCK"
    const val EXPORTED = "EXPORTED"
    const val DELETED = "DELETED"
}

object AuditAction {
    const val CREATE = "CREATE"
    const val UPDATE = "UPDATE"
    const val EXPORT = "EXPORT"
    const val RESTORE = "RESTORE"
    const val DELETE = "DELETE"
}

@Entity(tableName = "warehouse_zones", indices = [Index(value = ["name"])])
data class WarehouseZoneEntity(
    @PrimaryKey @ColumnInfo(name = "record_id") val recordId: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String = "",
    @ColumnInfo(name = "schema_version") val schemaVersion: Int = DataIntegrityManager.CURRENT_SCHEMA_VERSION,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "data_checksum") val dataChecksum: String = ""
)

@Entity(
    tableName = "cartons",
    foreignKeys = [ForeignKey(
        entity = WarehouseZoneEntity::class,
        parentColumns = ["record_id"],
        childColumns = ["zone_id"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [
        Index(value = ["zone_id"]), Index(value = ["material_code"]),
        Index(value = ["code"]), Index(value = ["po_number"]),
        Index(value = ["lot_number"]), Index(value = ["status"]),
        Index(value = ["imported_at"])
    ]
)
data class CartonEntity(
    @PrimaryKey @ColumnInfo(name = "record_id") val recordId: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "zone_id") val zoneId: String,
    @ColumnInfo(name = "material_code") val materialCode: String = "",
    val code: String = "",
    @ColumnInfo(name = "product_name") val productName: String = "",
    val specification: String = "",
    val quantity: String = "",
    @ColumnInfo(name = "po_number") val poNumber: String = "",
    @ColumnInfo(name = "lot_number") val lotNumber: String = "",
    val date: String = "",
    val supplier: String = "",
    @ColumnInfo(name = "barcode_value") val barcodeValue: String = "",
    @ColumnInfo(name = "raw_ocr_text") val rawOcrText: String = "",
    val status: String = CartonStatus.IN_STOCK,
    @ColumnInfo(name = "imported_at") val importedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "exported_at") val exportedAt: Long? = null,
    @ColumnInfo(name = "schema_version") val schemaVersion: Int = DataIntegrityManager.CURRENT_SCHEMA_VERSION,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "data_checksum") val dataChecksum: String = ""
)

@Entity(tableName = "audit_history", indices = [Index(value = ["timestamp"]), Index(value = ["entity_id"])])
data class AuditHistoryEntity(
    @PrimaryKey @ColumnInfo(name = "record_id") val recordId: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "entity_type") val entityType: String,
    @ColumnInfo(name = "entity_id") val entityId: String,
    @ColumnInfo(name = "zone_id") val zoneId: String? = null,
    val action: String,
    val summary: String,
    val timestamp: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "schema_version") val schemaVersion: Int = DataIntegrityManager.CURRENT_SCHEMA_VERSION,
    @ColumnInfo(name = "data_checksum") val dataChecksum: String = ""
)

data class ZoneWithStats(
    @ColumnInfo(name = "record_id") val recordId: String,
    val name: String,
    val description: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "in_stock_count") val inStockCount: Int,
    @ColumnInfo(name = "exported_count") val exportedCount: Int
)
