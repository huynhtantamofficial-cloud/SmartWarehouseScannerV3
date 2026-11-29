package com.smartwarehouse.scanner.database

import android.content.Context
import androidx.room.Room
import com.smartwarehouse.scanner.migration.DatabaseMigrations
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): SmartWarehouseDatabase {
        return Room.databaseBuilder(
            context, SmartWarehouseDatabase::class.java, SmartWarehouseDatabase.DATABASE_NAME
        ).addMigrations(*DatabaseMigrations.ALL_MIGRATIONS).build()
    }

    @Provides fun provideWarehouseZoneDao(db: SmartWarehouseDatabase) = db.warehouseZoneDao()
    @Provides fun provideCartonDao(db: SmartWarehouseDatabase) = db.cartonDao()
    @Provides fun provideAuditHistoryDao(db: SmartWarehouseDatabase) = db.auditHistoryDao()
}
