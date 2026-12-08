package com.campuseats.storage.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        MerchantEntity::class,
        ChannelEntryEntity::class,
        CustomGroupEntity::class,
        MerchantGroupCrossRef::class,
        MealRecordEntity::class,
        GroupBuyActivityEntity::class,
        CaptureLeadEntity::class,
        PriceCheckPlanEntity::class,
        CaptureAuditLogEntity::class,
    ],
    // #18 新增 capture_audit_logs 滚动审计表，升到 7（V1 未发布，fallbackToDestructiveMigration）。
    version = 7,
    exportSchema = true,
)
@TypeConverters(RoomConverters::class)
abstract class CampusEatsDatabase : RoomDatabase() {
    abstract fun merchantDao(): MerchantDao
    abstract fun customGroupDao(): CustomGroupDao
    abstract fun mealRecordDao(): MealRecordDao
    abstract fun groupBuyActivityDao(): GroupBuyActivityDao
    abstract fun captureLeadDao(): CaptureLeadDao
    abstract fun priceCheckPlanDao(): PriceCheckPlanDao
    abstract fun captureAuditLogDao(): CaptureAuditLogDao

    companion object {
        private const val DB_NAME = "campus_eats.db"

        fun create(context: Context): CampusEatsDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                CampusEatsDatabase::class.java,
                DB_NAME,
            )
                // V1 尚未发布，开发期结构演进直接重建本地库，避免半成品迁移脚本。
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}
