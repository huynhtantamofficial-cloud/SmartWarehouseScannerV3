package com.smartwarehouse.scanner.database

import androidx.room.*
import kotlinx.coroutines.flow.Flow

data class CartonWithZone(
    @Embedded val carton: CartonEntity,
    @ColumnInfo(name = "zone_name") val zoneName: String
)

@Dao
interface WarehouseZoneDao {
    @Query("""
        SELECT z.record_id, z.name, z.description, z.created_at, z.updated_at,
               SUM(CASE WHEN c.status = 'IN_STOCK' THEN 1 ELSE 0 END) AS in_stock_count,
               SUM(CASE WHEN c.status = 'EXPORTED' THEN 1 ELSE 0 END) AS exported_count
        FROM warehouse_zones z
        LEFT JOIN cartons c ON z.record_id = c.zone_id
        WHERE (:query = '' OR z.name LIKE '%' || :query || '%' OR z.description LIKE '%' || :query || '%')
        GROUP BY z.record_id ORDER BY z.created_at DESC
    """)
    fun observeZonesWithStats(query: String): Flow<List<ZoneWithStats>>

    @Query("SELECT * FROM warehouse_zones WHERE record_id = :zoneId LIMIT 1")
    suspend fun getZoneById(zoneId: String): WarehouseZoneEntity?

    @Query("SELECT * FROM warehouse_zones ORDER BY created_at ASC")
    suspend fun getAllZonesOnce(): List<WarehouseZoneEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertZone(zone: WarehouseZoneEntity)

    @Update
    suspend fun updateZone(zone: WarehouseZoneEntity)

    @Query("DELETE FROM warehouse_zones WHERE record_id = :zoneId")
    suspend fun deleteZoneById(zoneId: String)
}

@Dao
interface CartonDao {
    @Query("SELECT * FROM cartons WHERE zone_id = :zoneId AND status != 'DELETED' ORDER BY imported_at DESC")
    fun observeCartonsByZone(zoneId: String): Flow<List<CartonEntity>>

    @Query("""
        SELECT c.*, z.name AS zone_name FROM cartons c
        INNER JOIN warehouse_zones z ON c.zone_id = z.record_id
        WHERE c.status != 'DELETED' AND (
            :query = '' OR
            c.material_code LIKE '%' || :query || '%' OR
            c.code LIKE '%' || :query || '%' OR
            c.product_name LIKE '%' || :query || '%' OR
            c.po_number LIKE '%' || :query || '%' OR
            c.lot_number LIKE '%' || :query || '%' OR
            c.barcode_value LIKE '%' || :query || '%' OR
            c.specification LIKE '%' || :query || '%' OR
            c.quantity LIKE '%' || :query || '%' OR
            c.date LIKE '%' || :query || '%' OR
            c.supplier LIKE '%' || :query || '%' OR
            c.raw_ocr_text LIKE '%' || :query || '%' OR
            z.name LIKE '%' || :query || '%'
        )
        ORDER BY c.imported_at DESC LIMIT 300
    """)
    fun searchAllCartons(query: String): Flow<List<CartonWithZone>>

    @Query("SELECT * FROM cartons WHERE record_id = :cartonId LIMIT 1")
    suspend fun getCartonById(cartonId: String): CartonEntity?

    @Query("SELECT * FROM cartons ORDER BY imported_at DESC")
    suspend fun getAllCartonsOnce(): List<CartonEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCarton(carton: CartonEntity)

    @Update
    suspend fun updateCarton(carton: CartonEntity)

    @Query("DELETE FROM cartons WHERE record_id IN (:ids)")
    suspend fun deleteCartonsByIds(ids: List<String>)
}

@Dao
interface AuditHistoryDao {
    @Query("SELECT * FROM audit_history ORDER BY timestamp DESC LIMIT 500")
    fun observeRecentHistory(): Flow<List<AuditHistoryEntity>>

    @Query("SELECT * FROM audit_history ORDER BY timestamp DESC")
    suspend fun getAllHistoryOnce(): List<AuditHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertHistory(entry: AuditHistoryEntity)
}
