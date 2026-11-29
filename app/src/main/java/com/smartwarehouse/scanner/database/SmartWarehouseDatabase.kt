package com.smartwarehouse.scanner.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [WarehouseZoneEntity::class, CartonEntity::class, AuditHistoryEntity::class],
    version = DataIntegrityManager.CURRENT_SCHEMA_VERSION,
    exportSchema = true
)
abstract class SmartWarehouseDatabase : RoomDatabase() {
    abstract fun warehouseZoneDao(): WarehouseZoneDao
    abstract fun cartonDao(): CartonDao
    abstract fun auditHistoryDao(): AuditHistoryDao

    companion object {
        const val DATABASE_NAME = "smart_warehouse_v3.db"
    }
}
