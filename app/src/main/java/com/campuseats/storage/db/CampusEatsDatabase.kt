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
    ],
    version = 5,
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
