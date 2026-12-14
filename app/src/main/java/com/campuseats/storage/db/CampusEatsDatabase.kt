package com.campuseats.storage.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.campuseats.storage.ChannelPlatform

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
        WatchSourceEntity::class,
        TasteProfileEntity::class,
        PantryItemEntity::class,
        TrackedItemEntity::class,
        PickupPointEntity::class,
        SourcePickupPointEntity::class,
        ActivityPickupPointEntity::class,
        MerchantPickupPointEntity::class,
        AiEgressAuditLogEntity::class,
        AiTokenUsageEntity::class,
        MerchantSuspectedRuleEntity::class,
        DurableInboxEntity::class,
        MerchantLearningSampleEntity::class,
    ],
    // #45 订单/备注；#46 物流与日历；#54 特别关注；#55 订单回看附图，升到 11。
    // #78 渠道平台统一「小程序」升到 14；用餐时间可空 + 六档餐段升到 15。
    // #93 饮食偏好单行表 + 用餐记录排除标记升到 16。
    // 批次级囤货条目表升到 17。
    // 跨全形态轻量关注单品表升到 18。
    // 囤货条目允许无商家私人来源并新增可选来源说明列，升到 19。
    // 常用取餐点表 + 来源↔取餐点多对多关联、活动/订单取餐点外键与时间来源，以及活动标签列，升到 20。
    // 活动补用餐日 / 用餐段 / 独立接龙标识与可订状态列，旧活动归为含糊保留，升到 21。
    // 活动↔取餐点多对多关联表，一场团餐可提供多个取餐点，旧主点回填为关联点，升到 22。
    // 商家表补午餐 / 晚餐常用预订窗口两列，辅助通知归属场次，升到 23。
    // 活动补关注标记与绝对提醒时刻列，预告待开团与关注提醒沿用，升到 24。
    // 用餐记录放宽商家引用并补商家名快照（未归属餐）+ 商家出摊节奏与当日出摊标记，合并升到 25。
    // #213 绑定来源补「信号即开团」标记列，升到 26；#215 本群词表覆盖列将并入同一迁移。
    // F 批收口：线索补归入活动关联列（自动捕获 / 抑制 / 人工转化时写入），升到 27。
    // 发团来源补触发闸门（收到即触发 / 按条件触发）与解析方式（纯本地 / AI 托管）列，升到 28。
    // #224 新增 AI 外发审计日志表与按次 Token 用量表，升到 29。
    // #245 商家运行画像：新增商家 AI 推测规律表 + 商家发团规律说明列（锁定规则），升到 30。
    // ADR-0017 持久化通知短期收件箱（48h TTL 队列 + 退避重试），升到 31。
    // #246 商家学习反馈样本表（纠偏 / 核实 / 确认 / 误判 / 落库佐证），升到 32。
    // #236 发团来源两层配置瘦身：旧「信号即开团」开关平滑迁入「收到即触发」，升到 33。
    // ADR-0019：活动补实选取餐点与取餐速记列，新增商家默认常用取餐点关联表，升到 34。
    version = 34,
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
    abstract fun watchSourceDao(): WatchSourceDao
    abstract fun tasteProfileDao(): TasteProfileDao
    abstract fun pantryItemDao(): PantryItemDao
    abstract fun trackedItemDao(): TrackedItemDao
    abstract fun pickupPointDao(): PickupPointDao
    abstract fun sourcePickupPointDao(): SourcePickupPointDao
    abstract fun activityPickupPointDao(): ActivityPickupPointDao
    abstract fun merchantPickupPointDao(): MerchantPickupPointDao
    abstract fun aiEgressAuditDao(): AiEgressAuditDao
    abstract fun aiTokenUsageDao(): AiTokenUsageDao
    abstract fun merchantSuspectedRuleDao(): MerchantSuspectedRuleDao
    abstract fun durableInboxDao(): DurableInboxDao
    abstract fun merchantLearningSampleDao(): MerchantLearningSampleDao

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

        /** 8 → 9：跟团订单补充物流推演、日历同步与收货省份字段。 */
        internal val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `group_buy_orders` ADD COLUMN `destinationProvince` TEXT")
                db.execSQL("ALTER TABLE `group_buy_orders` ADD COLUMN `distanceTierOverride` TEXT")
                db.execSQL("ALTER TABLE `group_buy_orders` ADD COLUMN `etaStartEpochDay` INTEGER")
                db.execSQL("ALTER TABLE `group_buy_orders` ADD COLUMN `etaEndEpochDay` INTEGER")
                db.execSQL("ALTER TABLE `group_buy_orders` ADD COLUMN `etaManuallyOverridden` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `group_buy_orders` ADD COLUMN `calendarEventId` TEXT")
                db.execSQL("ALTER TABLE `group_buy_orders` ADD COLUMN `calendarSyncEnabled` INTEGER NOT NULL DEFAULT 1")
            }
        }

        /** 9 → 10：新增「特别关注」来源表，绑定微信群 / 商家私聊到商家。 */
        internal val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `watch_sources` (
                        `id` TEXT NOT NULL,
                        `merchantId` TEXT NOT NULL,
                        `sourceName` TEXT NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `createdAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`merchantId`) REFERENCES `merchants`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_watch_sources_merchantId` " +
                        "ON `watch_sources` (`merchantId`)"
                )
            }
        }

        /** 10 → 11：跟团订单补充本地回看附图引用（二进制不落 Room）。 */
        internal val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `group_buy_orders` ADD COLUMN `orderImagePaths` TEXT NOT NULL DEFAULT ''")
            }
        }

        /** 11 → 12：开团活动显式形态；旧数据按所属商家供给形态回填。 */
        internal val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `group_buy_activities` ADD COLUMN `activityMode` TEXT NOT NULL " +
                        "DEFAULT 'CAMPUS_GROUP_MEAL'"
                )
                db.execSQL(
                    """
                    UPDATE `group_buy_activities`
                    SET `activityMode` = 'ONLINE_GROUP_BUY'
                    WHERE `merchantId` IN (
                        SELECT `id` FROM `merchants` WHERE `supplyMode` = 'ONLINE_BAKERY'
                    )
                    """.trimIndent()
                )
            }
        }

        /** 12 → 13：特别关注来源可配置本地屏蔽词，命中即静默丢弃。 */
        internal val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `watch_sources` ADD COLUMN `ignoredKeywords` TEXT NOT NULL DEFAULT '[]'"
                )
            }
        }

        /**
         * 13 → 14：旧「群接龙 / 快团团 / 微信小程序」渠道入口收拢为统一「小程序」；
         * 别名（label）为空的旧行先用旧平台展示名回填，避免升级后名称丢失，跳转能力不变（#80）。
         */
        internal val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ChannelPlatform.LEGACY_MINI_PROGRAM.forEach { (raw, displayName) ->
                    db.execSQL(
                        "UPDATE `channel_entries` SET `label` = '$displayName' " +
                            "WHERE `platform` = '$raw' AND (TRIM(`label`) IS NULL OR TRIM(`label`) = '')"
                    )
                }
                val legacyIn = ChannelPlatform.LEGACY_MINI_PROGRAM.keys
                    .joinToString(",") { "'$it'" }
                db.execSQL(
                    "UPDATE `channel_entries` SET `platform` = 'MINI_PROGRAM' " +
                        "WHERE `platform` IN ($legacyIn)"
                )
            }
        }

        /**
         * 14 → 15：用餐记录用餐时间放宽为可空并新增可空餐段列（#83）；
         * 旧三档商家印象值仍是四档枚举的合法取值，无需回填。
         */
        internal val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `meal_records_new` (
                        `id` TEXT NOT NULL,
                        `merchantId` TEXT NOT NULL,
                        `channelEntryId` TEXT,
                        `eatenAtEpochMillis` INTEGER,
                        `mealSlot` TEXT,
                        `itemNames` TEXT NOT NULL,
                        `paidPriceCents` INTEGER,
                        `couponNote` TEXT,
                        `sentiment` TEXT,
                        `reviewNote` TEXT,
                        `photoPaths` TEXT NOT NULL,
                        `createdAtEpochMillis` INTEGER NOT NULL,
                        `updatedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`merchantId`) REFERENCES `merchants`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `meal_records_new`
                        (id, merchantId, channelEntryId, eatenAtEpochMillis, itemNames, paidPriceCents,
                         couponNote, sentiment, reviewNote, photoPaths, createdAtEpochMillis, updatedAtEpochMillis)
                    SELECT id, merchantId, channelEntryId, eatenAtEpochMillis, itemNames, paidPriceCents,
                         couponNote, sentiment, reviewNote, photoPaths, createdAtEpochMillis, updatedAtEpochMillis
                    FROM `meal_records`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `meal_records`")
                db.execSQL("ALTER TABLE `meal_records_new` RENAME TO `meal_records`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_meal_records_merchantId` " +
                        "ON `meal_records` (`merchantId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_meal_records_eatenAtEpochMillis` " +
                        "ON `meal_records` (`eatenAtEpochMillis`)"
                )
            }
        }

        /**
         * 15 → 16：用餐记录新增默认关闭的偏好排除标记；新建饮食偏好单行表。
         * 既有记录的排除标记默认 false，不回填历史用餐偏好。
         */
        internal val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `meal_records` ADD COLUMN `excludeFromTasteProfile` " +
                        "INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `taste_profile` (
                        `id` TEXT NOT NULL,
                        `schemaVersion` INTEGER NOT NULL,
                        `userLockedJson` TEXT NOT NULL,
                        `aiInferredJson` TEXT NOT NULL,
                        `suppressedTagsJson` TEXT NOT NULL,
                        `previousAiSnapshotJson` TEXT,
                        `updatedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * 16 → 17：新增批次级囤货条目表；来源订单 ID 用于跟团订单一键入库溯源，
         * 临期提醒天数用于临期汇总提醒。
         */
        internal val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pantry_items` (
                        `id` TEXT NOT NULL,
                        `merchantId` TEXT NOT NULL,
                        `itemName` TEXT NOT NULL,
                        `quantity` INTEGER NOT NULL,
                        `unit` TEXT NOT NULL,
                        `storageType` TEXT NOT NULL,
                        `producedOnEpochDay` INTEGER,
                        `expiresOnEpochDay` INTEGER,
                        `reminderDaysBefore` INTEGER NOT NULL,
                        `referencePriceCents` INTEGER,
                        `sourceOrderId` TEXT,
                        `note` TEXT,
                        `depletedAtEpochMillis` INTEGER,
                        `createdAtEpochMillis` INTEGER NOT NULL,
                        `updatedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`merchantId`) REFERENCES `merchants`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pantry_items_merchantId` " +
                        "ON `pantry_items` (`merchantId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pantry_items_expiresOnEpochDay` " +
                        "ON `pantry_items` (`expiresOnEpochDay`)"
                )
            }
        }

        /**
         * 17 → 18：新增跨全形态轻量关注单品表；归属任意商家，
         * 记录品名、三档状态与可选目标好价备注。
         */
        internal val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tracked_items` (
                        `id` TEXT NOT NULL,
                        `merchantId` TEXT NOT NULL,
                        `itemName` TEXT NOT NULL,
                        `tag` TEXT NOT NULL,
                        `targetPriceNote` TEXT,
                        `createdAtEpochMillis` INTEGER NOT NULL,
                        `updatedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`merchantId`) REFERENCES `merchants`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_tracked_items_merchantId` " +
                        "ON `tracked_items` (`merchantId`)"
                )
            }
        }

        /**
         * 18 → 19：囤货条目放宽归属约束，merchantId 改为可空以支持无商家私人来源，
         * 并新增可空来源说明列。旧的已绑定商家行原样保留，来源说明默认空；
         * 受 SQLite 列约束不可在线改写，整表重建后回迁数据并重建索引。
         */
        internal val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pantry_items_new` (
                        `id` TEXT NOT NULL,
                        `merchantId` TEXT,
                        `itemName` TEXT NOT NULL,
                        `quantity` INTEGER NOT NULL,
                        `unit` TEXT NOT NULL,
                        `storageType` TEXT NOT NULL,
                        `producedOnEpochDay` INTEGER,
                        `expiresOnEpochDay` INTEGER,
                        `reminderDaysBefore` INTEGER NOT NULL,
                        `referencePriceCents` INTEGER,
                        `sourceOrderId` TEXT,
                        `note` TEXT,
                        `sourceLabel` TEXT,
                        `depletedAtEpochMillis` INTEGER,
                        `createdAtEpochMillis` INTEGER NOT NULL,
                        `updatedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`merchantId`) REFERENCES `merchants`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `pantry_items_new`
                        (id, merchantId, itemName, quantity, unit, storageType, producedOnEpochDay,
                         expiresOnEpochDay, reminderDaysBefore, referencePriceCents, sourceOrderId,
                         note, sourceLabel, depletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis)
                    SELECT id, merchantId, itemName, quantity, unit, storageType, producedOnEpochDay,
                         expiresOnEpochDay, reminderDaysBefore, referencePriceCents, sourceOrderId,
                         note, NULL, depletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis
                    FROM `pantry_items`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `pantry_items`")
                db.execSQL("ALTER TABLE `pantry_items_new` RENAME TO `pantry_items`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pantry_items_merchantId` " +
                        "ON `pantry_items` (`merchantId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pantry_items_expiresOnEpochDay` " +
                        "ON `pantry_items` (`expiresOnEpochDay`)"
                )
            }
        }

        /**
         * 19 → 20：
         * - 新增用户级常用取餐点表（名称、别名、排序序号与时间戳）及排序索引；
         * - 新建发团来源 ↔ 取餐点多对多关联表，两侧父行删除时关联行级联清理；
         * - 活动与订单各挂一个可空取餐点外键（删除常用点时置空），活动另挂取餐点原文与时间来源，
         *   发团来源记录上次选择的取餐点作为记忆；SQLite 无法用 ALTER 追加外键，活动 / 订单按整表重建后回迁既有行；
         * - 活动新增可多选、可复用的标签列（JSON 字符串数组），旧活动标签默认为空，不回填历史内容。
         * 旧库无取餐点相关表，建表后为空；既有商家、活动、订单、发团来源等数据原样保留。
         */
        internal val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pickup_points` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `aliases` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAtEpochMillis` INTEGER NOT NULL,
                        `updatedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pickup_points_sortOrder` " +
                        "ON `pickup_points` (`sortOrder`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `source_pickup_points` (
                        `watchSourceId` TEXT NOT NULL,
                        `pickupPointId` TEXT NOT NULL,
                        PRIMARY KEY(`watchSourceId`, `pickupPointId`),
                        FOREIGN KEY(`watchSourceId`) REFERENCES `watch_sources`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`pickupPointId`) REFERENCES `pickup_points`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_source_pickup_points_pickupPointId` " +
                        "ON `source_pickup_points` (`pickupPointId`)"
                )

                // 发团来源上次选择的取餐点：纯记忆列，预选时校验仍在支持集合内才采用。
                db.execSQL(
                    "ALTER TABLE `watch_sources` ADD COLUMN `lastPickupPointId` TEXT"
                )

                // 活动整表重建：追加标签列、可空取餐点外键与索引、取餐点原文与时间来源；旧行回迁。
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `group_buy_activities_new` (
                        `id` TEXT NOT NULL,
                        `merchantId` TEXT NOT NULL,
                        `activityMode` TEXT NOT NULL,
                        `channelEntryId` TEXT,
                        `openAtEpochMillis` INTEGER,
                        `cutoffAtEpochMillis` INTEGER,
                        `cutoffIsEstimated` INTEGER NOT NULL,
                        `pickupAtEpochMillis` INTEGER,
                        `summary` TEXT NOT NULL,
                        `isClosed` INTEGER NOT NULL,
                        `disposition` TEXT NOT NULL,
                        `manuallyEdited` INTEGER NOT NULL,
                        `openLeadMinutesOverride` INTEGER,
                        `cutoffLeadMinutesOverride` INTEGER,
                        `calendarEventId` TEXT,
                        `tags` TEXT NOT NULL DEFAULT '[]',
                        `pickupPointId` TEXT,
                        `pickupPointRaw` TEXT,
                        `timeSource` TEXT NOT NULL DEFAULT 'MANUAL',
                        `createdAtEpochMillis` INTEGER NOT NULL,
                        `updatedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`merchantId`) REFERENCES `merchants`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`pickupPointId`) REFERENCES `pickup_points`(`id`)
                            ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `group_buy_activities_new`
                        (id, merchantId, activityMode, channelEntryId, openAtEpochMillis, cutoffAtEpochMillis,
                         cutoffIsEstimated, pickupAtEpochMillis, summary, isClosed, disposition, manuallyEdited,
                         openLeadMinutesOverride, cutoffLeadMinutesOverride, calendarEventId, tags,
                         pickupPointId, pickupPointRaw, timeSource, createdAtEpochMillis, updatedAtEpochMillis)
                    SELECT id, merchantId, activityMode, channelEntryId, openAtEpochMillis, cutoffAtEpochMillis,
                        cutoffIsEstimated, pickupAtEpochMillis, summary, isClosed, disposition, manuallyEdited,
                        openLeadMinutesOverride, cutoffLeadMinutesOverride, calendarEventId, '[]',
                        NULL, NULL, 'MANUAL', createdAtEpochMillis, updatedAtEpochMillis
                    FROM `group_buy_activities`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `group_buy_activities`")
                db.execSQL("ALTER TABLE `group_buy_activities_new` RENAME TO `group_buy_activities`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_group_buy_activities_merchantId` " +
                        "ON `group_buy_activities` (`merchantId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_group_buy_activities_cutoffAtEpochMillis` " +
                        "ON `group_buy_activities` (`cutoffAtEpochMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_group_buy_activities_openAtEpochMillis` " +
                        "ON `group_buy_activities` (`openAtEpochMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_group_buy_activities_pickupPointId` " +
                        "ON `group_buy_activities` (`pickupPointId`)"
                )

                // 订单整表重建：同上，追加可空取餐点外键与索引。
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `group_buy_orders_new` (
                        `id` TEXT NOT NULL,
                        `activityId` TEXT NOT NULL,
                        `items` TEXT NOT NULL,
                        `totalPaidCents` INTEGER,
                        `totalManuallyOverridden` INTEGER NOT NULL,
                        `shipDateEpochDay` INTEGER,
                        `courier` TEXT,
                        `origin` TEXT,
                        `destinationProvince` TEXT,
                        `distanceTierOverride` TEXT,
                        `etaStartEpochDay` INTEGER,
                        `etaEndEpochDay` INTEGER,
                        `etaManuallyOverridden` INTEGER NOT NULL,
                        `calendarEventId` TEXT,
                        `calendarSyncEnabled` INTEGER NOT NULL,
                        `notes` TEXT,
                        `orderImagePaths` TEXT NOT NULL,
                        `pickupPointId` TEXT,
                        `pickupPointRaw` TEXT,
                        `createdAtEpochMillis` INTEGER NOT NULL,
                        `updatedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`activityId`) REFERENCES `group_buy_activities`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`pickupPointId`) REFERENCES `pickup_points`(`id`)
                            ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `group_buy_orders_new`
                        (id, activityId, items, totalPaidCents, totalManuallyOverridden, shipDateEpochDay,
                         courier, origin, destinationProvince, distanceTierOverride, etaStartEpochDay,
                         etaEndEpochDay, etaManuallyOverridden, calendarEventId, calendarSyncEnabled,
                         notes, orderImagePaths, pickupPointId, pickupPointRaw,
                         createdAtEpochMillis, updatedAtEpochMillis)
                    SELECT id, activityId, items, totalPaidCents, totalManuallyOverridden, shipDateEpochDay,
                        courier, origin, destinationProvince, distanceTierOverride, etaStartEpochDay,
                        etaEndEpochDay, etaManuallyOverridden, calendarEventId, calendarSyncEnabled,
                        notes, orderImagePaths, NULL, NULL, createdAtEpochMillis, updatedAtEpochMillis
                    FROM `group_buy_orders`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `group_buy_orders`")
                db.execSQL("ALTER TABLE `group_buy_orders_new` RENAME TO `group_buy_orders`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_group_buy_orders_activityId` " +
                        "ON `group_buy_orders` (`activityId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_group_buy_orders_shipDateEpochDay` " +
                        "ON `group_buy_orders` (`shipDateEpochDay`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_group_buy_orders_pickupPointId` " +
                        "ON `group_buy_orders` (`pickupPointId`)"
                )
            }
        }

        /**
         * 20 → 21：活动补场次归属与可订状态列。
         * - 用餐日、用餐段、独立接龙标识均可空：旧活动归属含糊，原样保留，可人工补充，不回填猜测；
         * - 可订状态非空默认 UNKNOWN（状态待核实），不把旧活动默认成正在接单；
         * - 新增「商家 + 用餐日 + 用餐段」归属索引，供同场合并与首页按场次读取复用。
         * 既有商家、活动、订单、取餐点与来源数据原样保留。
         */
        internal val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `group_buy_activities` ADD COLUMN `mealDateEpochDay` INTEGER"
                )
                db.execSQL(
                    "ALTER TABLE `group_buy_activities` ADD COLUMN `mealSlot` TEXT"
                )
                db.execSQL(
                    "ALTER TABLE `group_buy_activities` ADD COLUMN `bookingKey` TEXT"
                )
                db.execSQL(
                    "ALTER TABLE `group_buy_activities` ADD COLUMN `bookingState` TEXT NOT NULL DEFAULT 'UNKNOWN'"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_group_buy_activities_merchantId_mealDateEpochDay_mealSlot` " +
                        "ON `group_buy_activities` (`merchantId`, `mealDateEpochDay`, `mealSlot`)"
                )
            }
        }

        /**
         * 21 → 22：新增活动 ↔ 取餐点多对多关联表。
         * - 一场团餐可提供 0..N 个可选取餐点；既有活动的主点（`pickupPointId`）回填为一条关联，
         *   保留活动身份与订单接续；悬空主点（父点已不存在）不回填，避免外键悬空。
         * - 活动既有主点列与订单取餐点列原样保留，作为兼容单点 / 订单实际选择。
         */
        internal val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `activity_pickup_points` (
                        `activityId` TEXT NOT NULL,
                        `pickupPointId` TEXT NOT NULL,
                        PRIMARY KEY(`activityId`, `pickupPointId`),
                        FOREIGN KEY(`activityId`) REFERENCES `group_buy_activities`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`pickupPointId`) REFERENCES `pickup_points`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_activity_pickup_points_pickupPointId` " +
                        "ON `activity_pickup_points` (`pickupPointId`)"
                )
                db.execSQL(
                    """
                    INSERT INTO `activity_pickup_points` (`activityId`, `pickupPointId`)
                    SELECT a.`id`, a.`pickupPointId`
                    FROM `group_buy_activities` a
                    JOIN `pickup_points` p ON p.`id` = a.`pickupPointId`
                    """.trimIndent()
                )
            }
        }

        /** 22 → 23：商家表补午餐 / 晚餐常用预订窗口两列，辅助通知归属场次。 */
        internal val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 仅对商家表追加两个可空窗口列；不重建活动 / 订单 / 取餐点表。
                db.execSQL(
                    "ALTER TABLE `merchants` ADD COLUMN `lunchBookingWindow` TEXT"
                )
                db.execSQL(
                    "ALTER TABLE `merchants` ADD COLUMN `dinnerBookingWindow` TEXT"
                )
            }
        }

        /**
         * 23 → 24：活动补关注标记与绝对提醒时刻列。
         * - 关注标记默认未关注（0），旧活动不回填关注态；
         * - 绝对提醒时刻可空，旧活动无绝对提醒，沿用相对提前分钟数 / 全局默认；
         * - 仅对 `group_buy_activities` 追加列，不重建表。
         */
        internal val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `group_buy_activities` ADD COLUMN `followed` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `group_buy_activities` ADD COLUMN `reminderAtEpochMillis` INTEGER"
                )
            }
        }

        /**
         * 24 → 25：两处结构变更合并为一次升版。
         * - `meal_records`：放宽商家引用（`merchantId` 可空）并新增可空的商家名快照列，
         *   用于「未归属餐」；旧行按原商家绑定原样保留，快照列留空。SQLite 无法在线改写列约束，
         *   故整表重建后回迁数据并重建索引。
         * - `merchants`：追加出摊节奏与当日出摊标记。存量商家一律回填为常驻（`PERMANENT`），
         *   当日标记留空即「今天未标记」。
         */
        internal val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `meal_records_new` (
                        `id` TEXT NOT NULL,
                        `merchantId` TEXT,
                        `channelEntryId` TEXT,
                        `eatenAtEpochMillis` INTEGER,
                        `mealSlot` TEXT,
                        `itemNames` TEXT NOT NULL,
                        `paidPriceCents` INTEGER,
                        `couponNote` TEXT,
                        `sentiment` TEXT,
                        `reviewNote` TEXT,
                        `photoPaths` TEXT NOT NULL,
                        `excludeFromTasteProfile` INTEGER NOT NULL,
                        `merchantNameSnapshot` TEXT,
                        `createdAtEpochMillis` INTEGER NOT NULL,
                        `updatedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`merchantId`) REFERENCES `merchants`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `meal_records_new`
                        (id, merchantId, channelEntryId, eatenAtEpochMillis, mealSlot, itemNames,
                         paidPriceCents, couponNote, sentiment, reviewNote, photoPaths,
                         excludeFromTasteProfile, merchantNameSnapshot, createdAtEpochMillis,
                         updatedAtEpochMillis)
                    SELECT id, merchantId, channelEntryId, eatenAtEpochMillis, mealSlot, itemNames,
                         paidPriceCents, couponNote, sentiment, reviewNote, photoPaths,
                         excludeFromTasteProfile, NULL, createdAtEpochMillis,
                         updatedAtEpochMillis
                    FROM `meal_records`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `meal_records`")
                db.execSQL("ALTER TABLE `meal_records_new` RENAME TO `meal_records`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_meal_records_merchantId` " +
                        "ON `meal_records` (`merchantId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_meal_records_eatenAtEpochMillis` " +
                        "ON `meal_records` (`eatenAtEpochMillis`)"
                )
                db.execSQL(
                    "ALTER TABLE `merchants` ADD COLUMN `schedule` TEXT NOT NULL DEFAULT 'PERMANENT'"
                )
                db.execSQL("ALTER TABLE `merchants` ADD COLUMN `openOnEpochDay` INTEGER")
            }
        }

        /**
         * 25 → 26：绑定发团来源补「信号即开团」开关与本群词表，线索 / 审计补命中可解释字段。
         *
         * 存量来源一律关开关（0）；本群词表为空对象，解析时按全局词表回退；
         * 历史 `ignoredKeywords` 列保留不删，解析时并入本群屏蔽词，避免升级丢词。
         */
        internal val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `watch_sources` ADD COLUMN `signalCreatesActivity` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `watch_sources` ADD COLUMN `keywordList` TEXT NOT NULL DEFAULT '{\"open\":[],\"stop\":[],\"block\":[]}'"
                )
                db.execSQL("ALTER TABLE `capture_leads` ADD COLUMN `hitKeyword` TEXT")
                db.execSQL("ALTER TABLE `capture_leads` ADD COLUMN `hitOrigin` TEXT")
                db.execSQL("ALTER TABLE `capture_leads` ADD COLUMN `hitCategory` TEXT")
                db.execSQL("ALTER TABLE `capture_audit_logs` ADD COLUMN `hitKeyword` TEXT")
                db.execSQL("ALTER TABLE `capture_audit_logs` ADD COLUMN `hitOrigin` TEXT")
            }
        }

        /**
         * 26 → 27：捕获线索补「归入活动」关联列，线索被自动捕获 / 抑制 / 人工转化后仍能回溯所归场次。
         *
         * 存量线索一律为空（历史线索只靠同商家 + 用餐日身份匹配），不回填、不猜归属。
         */
        internal val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `capture_leads` ADD COLUMN `activityId` TEXT")
            }
        }

        /**
         * 27 → 28：发团来源补触发闸门与解析方式配置。
         *
         * 存量来源一律回填为「按条件触发 + 纯本地识别」：旧词表（开团 / 停接 / 屏蔽 / 历史屏蔽词）
         * 归一化后转入自定义触发词；旧词表本身为空时触发词即为空。解析方式纯本地，零外发；
         * AI 托管调用链后续单独落地。
         */
        internal val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `watch_sources` ADD COLUMN `triggerMode` TEXT NOT NULL DEFAULT 'CONDITIONAL'"
                )
                db.execSQL(
                    "ALTER TABLE `watch_sources` ADD COLUMN `triggerAtAll` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `watch_sources` ADD COLUMN `triggerSenders` TEXT NOT NULL DEFAULT '[]'"
                )
                db.execSQL(
                    "ALTER TABLE `watch_sources` ADD COLUMN `triggerAttachments` TEXT NOT NULL DEFAULT '[]'"
                )
                db.execSQL(
                    "ALTER TABLE `watch_sources` ADD COLUMN `triggerKeywords` TEXT NOT NULL DEFAULT '[]'"
                )
                db.execSQL(
                    "ALTER TABLE `watch_sources` ADD COLUMN `parseMode` TEXT NOT NULL DEFAULT 'LOCAL_ONLY'"
                )

                // 旧关键词转入触发词，避免迁移后出现无任何条件、静默失效的来源。
                val converters = RoomConverters()
                db.query("SELECT `id`, `keywordList`, `ignoredKeywords` FROM `watch_sources`").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        val stored = converters.toStoredKeywordList(cursor.getString(1))
                        val ignored = converters.toStringList(cursor.getString(2))
                        val triggerWords = (stored.open + stored.stop + stored.block + ignored)
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .distinct()
                        db.execSQL(
                            "UPDATE `watch_sources` SET `triggerKeywords` = ? WHERE `id` = ?",
                            arrayOf(converters.fromStringList(triggerWords), id),
                        )
                    }
                }
            }
        }

        /**
         * 28 → 29：#224 新增 AI 外发审计日志表（7 天滚动）与按次 Token 用量表（按功能维度聚合今日 / 本月）。
         * 两张新表与既有数据无关联外键，旧库原样保留；存量无历史外发记录，不回填。
         */
        internal val MIGRATION_28_29 = object : Migration(28, 29) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_egress_audit_logs` (
                        `id` TEXT NOT NULL,
                        `createdAtEpochMillis` INTEGER NOT NULL,
                        `module` TEXT NOT NULL,
                        `sourceLabel` TEXT,
                        `redacted` INTEGER NOT NULL,
                        `summary` TEXT,
                        `outcome` TEXT NOT NULL,
                        `modelResult` TEXT,
                        `promptTokens` INTEGER NOT NULL,
                        `completionTokens` INTEGER NOT NULL,
                        `totalTokens` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ai_egress_audit_logs_createdAtEpochMillis` " +
                        "ON `ai_egress_audit_logs` (`createdAtEpochMillis`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_token_usage_records` (
                        `id` TEXT NOT NULL,
                        `epochMillis` INTEGER NOT NULL,
                        `module` TEXT NOT NULL,
                        `promptTokens` INTEGER NOT NULL,
                        `completionTokens` INTEGER NOT NULL,
                        `totalTokens` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ai_token_usage_records_epochMillis` " +
                        "ON `ai_token_usage_records` (`epochMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ai_token_usage_records_module` " +
                        "ON `ai_token_usage_records` (`module`)"
                )
            }
        }

        /**
         * 29 → 30：#245 商家运行画像。
         * - 新增「商家 AI 推测规律」表：按商家存结构化推测规律（类别 / 可读文本 / ACTIVE·IGNORED /
         *   上次提炼水位线）；`IGNORED` 为永久屏蔽项，后续提炼不得复活。
         * - 商家表追加可空「发团规律说明」列（锁定规则）；旧库为空，读取按 null 处理。
         * 既有商家 / 活动 / 订单 / 来源等数据原样保留，不回填、不猜测。
         */
        internal val MIGRATION_29_30 = object : Migration(29, 30) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `merchants` ADD COLUMN `ruleNote` TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `merchant_suspected_rules` (
                        `id` TEXT NOT NULL,
                        `merchantId` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `status` TEXT NOT NULL DEFAULT 'ACTIVE',
                        `watermarkEpochMillis` INTEGER,
                        `createdAtEpochMillis` INTEGER NOT NULL,
                        `updatedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`merchantId`) REFERENCES `merchants`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_merchant_suspected_rules_merchantId` " +
                        "ON `merchant_suspected_rules` (`merchantId`)"
                )
            }
        }

        /**
         * 30 → 31：新增持久化通知短期收件箱表（ADR-0017）。
         * 新表与既有数据无关联外键，旧库原样保留；存量无历史入队记录，不回填。
         */
        internal val MIGRATION_30_31 = object : Migration(30, 31) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `durable_inbox` (
                        `id` TEXT NOT NULL,
                        `sourceKey` TEXT NOT NULL,
                        `merchantId` TEXT,
                        `rawBody` TEXT NOT NULL,
                        `receivedAt` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `nextRetryAt` INTEGER,
                        `expiresAt` INTEGER NOT NULL,
                        `channelTarget` TEXT,
                        `isOwnMessage` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_durable_inbox_sourceKey` " +
                        "ON `durable_inbox` (`sourceKey`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_durable_inbox_status` " +
                        "ON `durable_inbox` (`status`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_durable_inbox_expiresAt` " +
                        "ON `durable_inbox` (`expiresAt`)"
                )
            }
        }

        /**
         * 31 → 32：#246 商家学习反馈样本表。
         * - 新增样本表：编辑修正 / 核实补全 / 确认无误 / 误判删除 / 常规落库五类事件，
         *   携带 AI 原始快照 JSON、用户最终值或摘要、高权重与消费标记；
         * - 样本只做累积与消费记录，规律结论统一写入 `merchant_suspected_rules`；
         * - 既有商家 / 活动 / 规律等数据原样保留，不回填、不猜测。
         */
        internal val MIGRATION_31_32 = object : Migration(31, 32) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `merchant_learning_samples` (
                        `id` TEXT NOT NULL,
                        `merchantId` TEXT NOT NULL,
                        `eventType` TEXT NOT NULL,
                        `aiSnapshotJson` TEXT NOT NULL,
                        `finalSummary` TEXT,
                        `diffSummary` TEXT,
                        `highWeight` INTEGER NOT NULL DEFAULT 0,
                        `consumed` INTEGER NOT NULL DEFAULT 0,
                        `createdAtEpochMillis` INTEGER NOT NULL,
                        `updatedAtEpochMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`merchantId`) REFERENCES `merchants`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_merchant_learning_samples_merchantId` " +
                        "ON `merchant_learning_samples` (`merchantId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_merchant_learning_samples_consumed` " +
                        "ON `merchant_learning_samples` (`consumed`)"
                )
            }
        }

        /**
         * 32 → 33：#236 发团来源两层配置瘦身。
         * - 既有开启「信号即开团」（`signalCreatesActivity = 1`）的来源自动迁移为
         *   `triggerMode = 'ANY_NOTIFICATION'`，并归零旧开关列，保留自动成场行为不回退。
         */
        internal val MIGRATION_32_33 = object : Migration(32, 33) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "UPDATE `watch_sources` SET `triggerMode` = 'ANY_NOTIFICATION', " +
                        "`signalCreatesActivity` = 0 WHERE `signalCreatesActivity` = 1",
                )
            }
        }

        /**
         * 33 → 34：ADR-0019 校园团餐轻跟团与商家默认取餐点。
         * - `group_buy_activities` 新增可空 `actualPickupPointId`（实选取餐点）与 `pickupNote`（取餐速记）；
         * - 新增 `merchant_pickup_points` 商家 ↔ 常用取餐点多对多关联表及双侧索引；
         * - 既有活动、商家与取餐点数据原样保留，不做静默清洗。
         */
        internal val MIGRATION_33_34 = object : Migration(33, 34) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `group_buy_activities` ADD COLUMN `actualPickupPointId` TEXT")
                db.execSQL("ALTER TABLE `group_buy_activities` ADD COLUMN `pickupNote` TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `merchant_pickup_points` (
                        `merchantId` TEXT NOT NULL,
                        `pickupPointId` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`merchantId`, `pickupPointId`),
                        FOREIGN KEY(`merchantId`) REFERENCES `merchants`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`pickupPointId`) REFERENCES `pickup_points`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_merchant_pickup_points_merchantId` " +
                        "ON `merchant_pickup_points` (`merchantId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_merchant_pickup_points_pickupPointId` " +
                        "ON `merchant_pickup_points` (`pickupPointId`)",
                )
            }
        }

        fun create(context: Context): CampusEatsDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                CampusEatsDatabase::class.java,
                DB_NAME,
            )
                .addMigrations(
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13,
                    MIGRATION_13_14,
                    MIGRATION_14_15,
                    MIGRATION_15_16,
                    MIGRATION_16_17,
                    MIGRATION_17_18,
                    MIGRATION_18_19,
                    MIGRATION_19_20,
                    MIGRATION_20_21,
                    MIGRATION_21_22,
                    MIGRATION_22_23,
                    MIGRATION_23_24,
                    MIGRATION_24_25,
                    MIGRATION_25_26,
                    MIGRATION_26_27,
                    MIGRATION_27_28,
                    MIGRATION_28_29,
                    MIGRATION_29_30,
                    MIGRATION_30_31,
                    MIGRATION_31_32,
                    MIGRATION_32_33,
                    MIGRATION_33_34,
                )
                // V1 尚未发布，开发期结构演进优先走迁移，缺失路径直接重建本地库。
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}
