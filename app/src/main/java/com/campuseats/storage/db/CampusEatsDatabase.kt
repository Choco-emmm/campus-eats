package com.campuseats.storage.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        MerchantEntity::class,
        ChannelEntryEntity::class,
        CustomGroupEntity::class,
        MerchantGroupCrossRef::class,
        MealRecordEntity::class,
        GroupBuyActivityEntity::class,
        GroupBuyOrderEntity::class,
        CaptureLeadEntity::class,
        PriceCheckPlanEntity::class,
        CaptureAuditLogEntity::class,
    ],
    // #45 商家备注 + 跟团订单（group_buy_orders），升到 8。
    version = 8,
    exportSchema = true,
)
@TypeConverters(RoomConverters::class)
abstract class CampusEatsDatabase : RoomDatabase() {
    abstract fun merchantDao(): MerchantDao
    abstract fun customGroupDao(): CustomGroupDao
    abstract fun mealRecordDao(): MealRecordDao
    abstract fun groupBuyActivityDao(): GroupBuyActivityDao
    abstract fun groupBuyOrderDao(): GroupBuyOrderDao
    abstract fun captureLeadDao(): CaptureLeadDao
    abstract fun priceCheckPlanDao(): PriceCheckPlanDao
    abstract fun captureAuditLogDao(): CaptureAuditLogDao

    companion object {
        private const val DB_NAME = "campus_eats.db"

        /** 7 → 8：新增商家纯文本备注与跟团订单表，保留既有活动与商家数据。 */
        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `merchants` ADD COLUMN `notes` TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `group_buy_orders` (
                        `id` TEXT NOT NULL,
                        `activityId` TEXT NOT NULL,
                        `items` TEXT NOT NULL,
                        `totalPaidCents` INTEGER,
                        `totalManuallyOverridden` INTEGER NOT NULL,
                        `shipDateEpochDay` INTEGER,
                        `courier` TEXT,
                        `origin` TEXT,
                        `notes` TEXT,
                        `createdAtEpochMillis` INTEGER NOT NULL,
                        `updatedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`activityId`) REFERENCES `group_buy_activities`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_group_buy_orders_activityId` " +
                        "ON `group_buy_orders` (`activityId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_group_buy_orders_shipDateEpochDay` " +
                        "ON `group_buy_orders` (`shipDateEpochDay`)"
                )
            }
        }

        fun create(context: Context): CampusEatsDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                CampusEatsDatabase::class.java,
                DB_NAME,
            )
                .addMigrations(MIGRATION_7_8)
                // V1 尚未发布，开发期结构演进优先走迁移，缺失路径直接重建本地库。
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}
