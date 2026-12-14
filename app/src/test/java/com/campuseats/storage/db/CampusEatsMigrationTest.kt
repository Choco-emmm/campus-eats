package com.campuseats.storage.db

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CampusEatsMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        CampusEatsDatabase::class.java,
    )

    @Test
    fun migration7To8KeepsMerchantsAndAddsOrderTable() {
        helper.createDatabase(DB_NAME, 7).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '旧甜品店', '[]', 'ONLINE_BAKERY', 'FAVORITE', NULL, 0, NULL, 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(DB_NAME, 8, true, CampusEatsDatabase.MIGRATION_7_8)

        db.query("SELECT name, notes FROM merchants WHERE id = 'm-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("旧甜品店")
            assertThat(cursor.isNull(1)).isTrue()
        }
        db.query("SELECT COUNT(*) FROM group_buy_orders").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(0)
        }
    }

    @Test
    fun migration8To9AddsEtaAndCalendarColumnsWithSafeDefaults() {
        helper.createDatabase(DB_NAME_8_9, 8).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '旧吐司店', '[]', 'ONLINE_BAKERY', 'FAVORITE', NULL, 0, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO group_buy_activities (id, merchantId, summary, disposition, cutoffIsEstimated, " +
                    "isClosed, manuallyEdited, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('a-1', 'm-1', '旧团', 'JOINED', 0, 0, 0, 1, 1)"
            )
            execSQL(
                "INSERT INTO group_buy_orders (id, activityId, items, totalPaidCents, totalManuallyOverridden, " +
                    "shipDateEpochDay, courier, origin, notes, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('o-1', 'a-1', '[]', 1800, 1, 20000, 'SF_EXPRESS_COLD', '杭州', NULL, 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(DB_NAME_8_9, 9, true, CampusEatsDatabase.MIGRATION_8_9)

        db.query(
            "SELECT destinationProvince, distanceTierOverride, etaStartEpochDay, etaEndEpochDay, " +
                "etaManuallyOverridden, calendarEventId, calendarSyncEnabled FROM group_buy_orders WHERE id = 'o-1'"
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.isNull(0)).isTrue()
            assertThat(cursor.isNull(1)).isTrue()
            assertThat(cursor.isNull(2)).isTrue()
            assertThat(cursor.isNull(3)).isTrue()
            assertThat(cursor.getInt(4)).isEqualTo(0)
            assertThat(cursor.isNull(5)).isTrue()
            assertThat(cursor.getInt(6)).isEqualTo(1)
        }
    }

    @Test
    fun migration9To10AddsWatchSourceTable() {
        helper.createDatabase(DB_NAME_9_10, 9).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '吐司店', '[]', 'ONLINE_BAKERY', 'FAVORITE', NULL, 0, NULL, 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(DB_NAME_9_10, 10, true, CampusEatsDatabase.MIGRATION_9_10)

        db.execSQL(
            "INSERT INTO watch_sources (id, merchantId, sourceName, sourceType, enabled, createdAtEpochMillis) " +
                "VALUES ('w-1', 'm-1', '吐司店团购群', 'GROUP_CHAT', 1, 1)"
        )
        db.query("SELECT sourceName, sourceType, enabled FROM watch_sources WHERE id = 'w-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("吐司店团购群")
            assertThat(cursor.getString(1)).isEqualTo("GROUP_CHAT")
            assertThat(cursor.getInt(2)).isEqualTo(1)
        }
    }

    @Test
    fun migration10To11AddsEmptyOrderImageListWithoutDroppingRow() {
        helper.createDatabase(DB_NAME_10_11, 10).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '吐司店', '[]', 'ONLINE_BAKERY', 'FAVORITE', NULL, 0, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO group_buy_activities (id, merchantId, summary, disposition, cutoffIsEstimated, " +
                    "isClosed, manuallyEdited, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('a-1', 'm-1', '旧团', 'JOINED', 0, 0, 0, 1, 1)"
            )
            execSQL(
                "INSERT INTO group_buy_orders (id, activityId, items, totalPaidCents, totalManuallyOverridden, " +
                    "shipDateEpochDay, courier, origin, destinationProvince, distanceTierOverride, " +
                    "etaStartEpochDay, etaEndEpochDay, etaManuallyOverridden, calendarEventId, " +
                    "calendarSyncEnabled, notes, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('o-1', 'a-1', '[]', 1800, 1, 20000, 'SF_EXPRESS_COLD', '杭州', NULL, NULL, " +
                    "NULL, NULL, 0, NULL, 1, '要切 6 片', 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(DB_NAME_10_11, 11, true, CampusEatsDatabase.MIGRATION_10_11)

        db.query("SELECT notes, orderImagePaths FROM group_buy_orders WHERE id = 'o-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("要切 6 片")
            assertThat(cursor.getString(1)).isEmpty()
        }
    }

    @Test
    fun migration11To12BackfillsActivityModeFromMerchantSupplyMode() {
        helper.createDatabase(DB_NAME_11_12, 11).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) VALUES " +
                    "('m-campus', '校园小馆', '[]', 'CAMPUS_GROUP_MEAL', 'FAVORITE', NULL, 0, NULL, 1, 1), " +
                    "('m-online', '线上吐司', '[]', 'ONLINE_BAKERY', 'FAVORITE', NULL, 0, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO group_buy_activities (id, merchantId, summary, disposition, cutoffIsEstimated, " +
                    "isClosed, manuallyEdited, createdAtEpochMillis, updatedAtEpochMillis) VALUES " +
                    "('a-campus', 'm-campus', '校园团', 'PENDING', 0, 0, 0, 1, 1), " +
                    "('a-online', 'm-online', '线上团', 'WATCHING', 0, 0, 0, 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(DB_NAME_11_12, 12, true, CampusEatsDatabase.MIGRATION_11_12)

        db.query("SELECT id, activityMode FROM group_buy_activities ORDER BY id").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("a-campus")
            assertThat(cursor.getString(1)).isEqualTo("CAMPUS_GROUP_MEAL")
            assertThat(cursor.moveToNext()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("a-online")
            assertThat(cursor.getString(1)).isEqualTo("ONLINE_GROUP_BUY")
        }
    }

    @Test
    fun migration12To13AddsWatchSourceIgnoredKeywordsWithEmptyDefault() {
        helper.createDatabase(DB_NAME_12_13, 12).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) VALUES " +
                    "('m-watch', '校园小馆', '[]', 'CAMPUS_GROUP_MEAL', 'FAVORITE', NULL, 0, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO watch_sources (id, merchantId, sourceName, sourceType, enabled, createdAtEpochMillis) " +
                    "VALUES ('w-1', 'm-watch', '校园小馆福利群', 'GROUP_CHAT', 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(DB_NAME_12_13, 13, true, CampusEatsDatabase.MIGRATION_12_13)

        db.query("SELECT id, ignoredKeywords FROM watch_sources").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("w-1")
            assertThat(cursor.getString(1)).isEqualTo("[]")
        }
    }

    @Test
    fun migration13To14_remapsLegacyMiniProgramPlatformsAndBackfillsEmptyLabel() {
        helper.createDatabase(DB_NAME_13_14, 13).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '接龙面包店', '[]', 'ONLINE_BAKERY', 'TO_EXPLORE', NULL, 0, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO channel_entries (id, merchantId, platform, label, rawTarget, isPreferred, createdAtEpochMillis) " +
                    "VALUES ('c-1', 'm-1', 'QUNJIELONG', '群接龙', '#小程序://群接龙/demoA', 1, 1)"
            )
            execSQL(
                "INSERT INTO channel_entries (id, merchantId, platform, label, rawTarget, isPreferred, createdAtEpochMillis) " +
                    "VALUES ('c-2', 'm-1', 'KUAITUANTUAN', '快团团', '#小程序://快团团/demoB', 0, 1)"
            )
            execSQL(
                "INSERT INTO channel_entries (id, merchantId, platform, label, rawTarget, isPreferred, createdAtEpochMillis) " +
                    "VALUES ('c-3', 'm-1', 'WECHAT_MINI_PROGRAM', '小程序店', '#小程序://面包店/demoC', 0, 1)"
            )
            execSQL(
                "INSERT INTO channel_entries (id, merchantId, platform, label, rawTarget, isPreferred, createdAtEpochMillis) " +
                    "VALUES ('c-4', 'm-1', 'QUNJIELONG', '', '#小程序://群接龙/demoD', 0, 1)"
            )
            execSQL(
                "INSERT INTO channel_entries (id, merchantId, platform, label, rawTarget, isPreferred, createdAtEpochMillis) " +
                    "VALUES ('c-5', 'm-1', 'KUAITUANTUAN', '', '#小程序://快团团/demoE', 0, 1)"
            )
            execSQL(
                "INSERT INTO channel_entries (id, merchantId, platform, label, rawTarget, isPreferred, createdAtEpochMillis) " +
                    "VALUES ('c-6', 'm-1', 'WECHAT_MINI_PROGRAM', '   ', '#小程序://面包店/demoF', 0, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_13_14,
            14,
            true,
            CampusEatsDatabase.MIGRATION_13_14,
        )

        db.query("SELECT id, platform, label FROM channel_entries ORDER BY id").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            do {
                assertThat(cursor.getString(1)).isEqualTo("MINI_PROGRAM")
            } while (cursor.moveToNext())
            cursor.moveToFirst()
            assertThat(cursor.getString(0)).isEqualTo("c-1")
            assertThat(cursor.getString(2)).isEqualTo("群接龙")
            cursor.moveToNext()
            assertThat(cursor.getString(0)).isEqualTo("c-2")
            assertThat(cursor.getString(2)).isEqualTo("快团团")
            cursor.moveToNext()
            assertThat(cursor.getString(0)).isEqualTo("c-3")
            assertThat(cursor.getString(2)).isEqualTo("小程序店")
            cursor.moveToNext()
            assertThat(cursor.getString(0)).isEqualTo("c-4")
            assertThat(cursor.getString(2)).isEqualTo("群接龙")
            cursor.moveToNext()
            assertThat(cursor.getString(0)).isEqualTo("c-5")
            assertThat(cursor.getString(2)).isEqualTo("快团团")
            cursor.moveToNext()
            assertThat(cursor.getString(0)).isEqualTo("c-6")
            assertThat(cursor.getString(2)).isEqualTo("微信小程序")
        }
        db.close()
    }

    @Test
    fun migration14To15_keepsLegacyTimedRowAndAllowsUntimedRecord() {
        val db = helper.createDatabase(DB_NAME_14_15, 13)
        db.execSQL(
            "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('m-1', '旧小馆', '[]', 'DELIVERY', 'TO_EXPLORE', NULL, 0, NULL, 1, 1)"
        )
        db.execSQL(
            "INSERT INTO meal_records (id, merchantId, channelEntryId, eatenAtEpochMillis, itemNames, " +
                "paidPriceCents, couponNote, sentiment, reviewNote, photoPaths, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('r-1', 'm-1', NULL, 1760000000000, '[\"双拼\"]', 1800, NULL, 'GOOD', NULL, '[]', 1, 1)"
        )

        CampusEatsDatabase.MIGRATION_14_15.migrate(db)

        // 旧的非空时间戳记录原样保留，旧三档印象值仍是合法枚举。
        db.query("SELECT eatenAtEpochMillis, mealSlot FROM meal_records WHERE id = 'r-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getLong(0)).isEqualTo(1760000000000L)
            assertThat(cursor.isNull(1)).isTrue()
        }
        // 迁移后允许插入不记时间、带餐段的新记录。
        db.execSQL(
            "INSERT INTO meal_records (id, merchantId, channelEntryId, eatenAtEpochMillis, mealSlot, itemNames, " +
                "paidPriceCents, couponNote, sentiment, reviewNote, photoPaths, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('r-2', 'm-1', NULL, NULL, 'DINNER', '[\"串\"]', NULL, NULL, NULL, NULL, '[]', 2, 2)"
        )
        db.query("SELECT eatenAtEpochMillis, mealSlot FROM meal_records WHERE id = 'r-2'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.isNull(0)).isTrue()
            assertThat(cursor.getString(1)).isEqualTo("DINNER")
        }
        db.close()
    }

    @Test
    fun migrationFrom13To15_validatesFinalSchemaAndPreservesLegacyRows() {
        helper.createDatabase(DB_NAME_13_15, 13).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '接龙面包店', '[]', 'ONLINE_BAKERY', 'FAVORITE', NULL, 0, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO channel_entries (id, merchantId, platform, label, rawTarget, isPreferred, createdAtEpochMillis) " +
                    "VALUES ('c-1', 'm-1', 'QUNJIELONG', '群接龙', '#小程序://群接龙/demoA', 1, 1)"
            )
            execSQL(
                "INSERT INTO meal_records (id, merchantId, channelEntryId, eatenAtEpochMillis, itemNames, " +
                    "paidPriceCents, couponNote, sentiment, reviewNote, photoPaths, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('r-1', 'm-1', NULL, 1760000000000, '[\"双拼\"]', 1800, NULL, 'GOOD', NULL, '[]', 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_13_15,
            15,
            true,
            CampusEatsDatabase.MIGRATION_13_14,
            CampusEatsDatabase.MIGRATION_14_15,
        )

        db.query("SELECT platform, label FROM channel_entries WHERE id = 'c-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("MINI_PROGRAM")
            assertThat(cursor.getString(1)).isEqualTo("群接龙")
        }
        db.query("SELECT eatenAtEpochMillis, mealSlot FROM meal_records WHERE id = 'r-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getLong(0)).isEqualTo(1760000000000L)
            assertThat(cursor.isNull(1)).isTrue()
        }
        db.execSQL(
            "INSERT INTO meal_records (id, merchantId, channelEntryId, eatenAtEpochMillis, mealSlot, itemNames, " +
                "paidPriceCents, couponNote, sentiment, reviewNote, photoPaths, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('r-2', 'm-1', NULL, NULL, 'BREAKFAST', '[\"豆浆\"]', NULL, NULL, NULL, NULL, '[]', 2, 2)"
        )
        db.query("SELECT mealSlot FROM meal_records WHERE id = 'r-2'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("BREAKFAST")
        }
        db.close()
    }

    @Test
    fun migration15To16_keepsRecordsDefaultsExclusionAndLeavesProfileEmpty() {
        helper.createDatabase(DB_NAME_15_16, 15).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '旧小馆', '[]', 'DELIVERY', 'TO_EXPLORE', NULL, 0, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO meal_records (id, merchantId, channelEntryId, eatenAtEpochMillis, mealSlot, " +
                    "itemNames, paidPriceCents, couponNote, sentiment, reviewNote, photoPaths, " +
                    "createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('r-1', 'm-1', NULL, 1760000000000, 'LUNCH', '[\"双拼\"]', 1800, NULL, " +
                    "'GOOD', NULL, '[]', 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_15_16,
            16,
            true,
            CampusEatsDatabase.MIGRATION_15_16,
        )

        db.query(
            "SELECT itemNames, excludeFromTasteProfile FROM meal_records WHERE id = 'r-1'",
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("[\"双拼\"]")
            assertThat(cursor.getInt(1)).isEqualTo(0)
        }
        db.query("SELECT COUNT(*) FROM taste_profile").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(0)
        }
        db.close()
    }

    @Test
    fun migration16To17_addsPantryItemsTableWithBatchColumns() {
        helper.createDatabase(DB_NAME_16_17, 16).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '旧小馆', '[]', 'DELIVERY', 'TO_EXPLORE', NULL, 0, NULL, 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_16_17,
            17,
            true,
            CampusEatsDatabase.MIGRATION_16_17,
        )

        db.execSQL(
            "INSERT INTO pantry_items (id, merchantId, itemName, quantity, unit, storageType, " +
                "producedOnEpochDay, expiresOnEpochDay, reminderDaysBefore, referencePriceCents, " +
                "sourceOrderId, note, depletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('p-1', 'm-1', '冷冻贝果', 3, '袋', 'FREEZER', 20000, 20010, 7, 1200, " +
                "NULL, '冰箱冷冻层', NULL, 1, 1)"
        )
        db.query(
            "SELECT itemName, quantity, unit, storageType, producedOnEpochDay, expiresOnEpochDay, " +
                "reminderDaysBefore, referencePriceCents, sourceOrderId, depletedAtEpochMillis " +
                "FROM pantry_items WHERE id = 'p-1'"
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("冷冻贝果")
            assertThat(cursor.getInt(1)).isEqualTo(3)
            assertThat(cursor.getString(2)).isEqualTo("袋")
            assertThat(cursor.getString(3)).isEqualTo("FREEZER")
            assertThat(cursor.getInt(4)).isEqualTo(20000)
            assertThat(cursor.getInt(5)).isEqualTo(20010)
            assertThat(cursor.getInt(6)).isEqualTo(7)
            assertThat(cursor.getLong(7)).isEqualTo(1200)
            assertThat(cursor.isNull(8)).isTrue()
            assertThat(cursor.isNull(9)).isTrue()
        }
        db.close()
    }

    @Test
    fun migration17To18_addsTrackedItemsTableWithNullablePriceNote() {
        helper.createDatabase(DB_NAME_17_18, 17).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '零售品牌', '[]', 'RETAIL_BRAND', 'FAVORITE', NULL, 0, NULL, 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_17_18,
            18,
            true,
            CampusEatsDatabase.MIGRATION_17_18,
        )

        db.execSQL(
            "INSERT INTO tracked_items (id, merchantId, itemName, tag, targetPriceNote, " +
                "createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('t-1', 'm-1', '辛拉面', 'STAPLE', NULL, 1, 1)"
        )
        db.query(
            "SELECT itemName, tag, targetPriceNote FROM tracked_items WHERE id = 't-1'"
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("辛拉面")
            assertThat(cursor.getString(1)).isEqualTo("STAPLE")
            assertThat(cursor.isNull(2)).isTrue()
        }

        // 列齐全与可空性：品名 / 状态 / 时间戳非空，目标好价备注可空。
        val expectedNotNull = setOf("id", "merchantId", "itemName", "tag", "createdAtEpochMillis", "updatedAtEpochMillis")
        val columns = mutableMapOf<String, Boolean>()
        db.query("PRAGMA table_info(`tracked_items`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            val notNullIdx = cursor.getColumnIndex("notnull")
            while (cursor.moveToNext()) {
                columns[cursor.getString(nameIdx)] = cursor.getInt(notNullIdx) == 1
            }
        }
        assertThat(columns.keys).containsExactly(
            "id", "merchantId", "itemName", "tag", "targetPriceNote",
            "createdAtEpochMillis", "updatedAtEpochMillis",
        )
        expectedNotNull.forEach { column ->
            assertThat(columns[column]).isTrue()
        }
        assertThat(columns["targetPriceNote"]).isFalse()
        db.close()
    }

    @Test
    fun migration18To19_allowsPrivatePantryAndKeepsLegacyBoundRow() {
        helper.createDatabase(DB_NAME_18_19, 18).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '旧小馆', '[]', 'DELIVERY', 'TO_EXPLORE', NULL, 0, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO pantry_items (id, merchantId, itemName, quantity, unit, storageType, " +
                    "producedOnEpochDay, expiresOnEpochDay, reminderDaysBefore, referencePriceCents, " +
                    "sourceOrderId, note, depletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('p-1', 'm-1', '冷冻贝果', 3, '袋', 'FREEZER', 20000, 20010, 7, 1200, " +
                    "NULL, '冰箱冷冻层', NULL, 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_18_19,
            19,
            true,
            CampusEatsDatabase.MIGRATION_18_19,
        )

        // 旧的已绑定商家行原样保留，来源说明列默认为空。
        db.query("SELECT merchantId, sourceLabel FROM pantry_items WHERE id = 'p-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("m-1")
            assertThat(cursor.isNull(1)).isTrue()
        }

        // 迁移后允许写入无商家私人条目，并携带来源说明。
        db.execSQL(
            "INSERT INTO pantry_items (id, merchantId, itemName, quantity, unit, storageType, " +
                "producedOnEpochDay, expiresOnEpochDay, reminderDaysBefore, referencePriceCents, " +
                "sourceOrderId, note, sourceLabel, depletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('p-2', NULL, '私寄核桃', 2, '袋', 'FRIDGE', NULL, NULL, 7, NULL, " +
                "NULL, NULL, '老妈寄的', NULL, 2, 2)"
        )
        db.query("SELECT merchantId, sourceLabel FROM pantry_items WHERE id = 'p-2'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.isNull(0)).isTrue()
            assertThat(cursor.getString(1)).isEqualTo("老妈寄的")
        }

        val columns = mutableMapOf<String, Boolean>()
        db.query("PRAGMA table_info(`pantry_items`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            val notNullIdx = cursor.getColumnIndex("notnull")
            while (cursor.moveToNext()) {
                columns[cursor.getString(nameIdx)] = cursor.getInt(notNullIdx) == 1
            }
        }
        assertThat(columns["merchantId"]).isFalse()
        assertThat(columns["sourceLabel"]).isFalse()
        db.close()
    }

    @Test
    fun migration19To20_addsTagsAndPickupPointsWithoutLosingLegacyRows() {
        helper.createDatabase(DB_NAME_19_20, 19).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '旧小馆', '[]', 'DELIVERY', 'TO_EXPLORE', NULL, 0, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO pantry_items (id, merchantId, itemName, quantity, unit, storageType, " +
                    "producedOnEpochDay, expiresOnEpochDay, reminderDaysBefore, referencePriceCents, " +
                    "sourceOrderId, note, sourceLabel, depletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('p-1', 'm-1', '冷冻贝果', 3, '袋', 'FREEZER', 20000, 20010, 7, 1200, " +
                    "NULL, '冰箱冷冻层', '老妈寄的', NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO watch_sources (id, merchantId, sourceName, sourceType, enabled, ignoredKeywords, " +
                    "createdAtEpochMillis) " +
                    "VALUES ('ws-1', 'm-1', '旧团群', 'GROUP_CHAT', 1, '[]', 1)"
            )
            execSQL(
                "INSERT INTO group_buy_activities (id, merchantId, activityMode, channelEntryId, openAtEpochMillis, " +
                    "cutoffAtEpochMillis, cutoffIsEstimated, pickupAtEpochMillis, summary, isClosed, disposition, " +
                    "manuallyEdited, openLeadMinutesOverride, cutoffLeadMinutesOverride, calendarEventId, " +
                    "createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('a-1', 'm-1', 'CAMPUS_GROUP_MEAL', NULL, NULL, 1000, 0, 1200, '旧团摘要', 0, " +
                    "'PENDING', 1, NULL, NULL, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO group_buy_orders (id, activityId, items, totalPaidCents, totalManuallyOverridden, " +
                    "shipDateEpochDay, courier, origin, destinationProvince, distanceTierOverride, etaStartEpochDay, " +
                    "etaEndEpochDay, etaManuallyOverridden, calendarEventId, calendarSyncEnabled, notes, " +
                    "orderImagePaths, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('o-1', 'a-1', '[]', 1800, 1, 20000, NULL, NULL, NULL, NULL, NULL, NULL, 0, NULL, 1, " +
                    "'旧备注', '[]', 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_19_20,
            20,
            true,
            CampusEatsDatabase.MIGRATION_19_20,
        )

        // 旧活动标签默认空数组，不回填历史内容。
        db.query("SELECT tags FROM group_buy_activities WHERE id = 'a-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("[]")
        }
        // 迁移后新标签列可正常写入。
        db.execSQL(
            "UPDATE group_buy_activities SET tags = ? WHERE id = 'a-1'",
            arrayOf("[\"面包\"]"),
        )
        db.query("SELECT tags FROM group_buy_activities WHERE id = 'a-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("[\"面包\"]")
        }

        // 既有商家与囤货行原样保留。
        db.query("SELECT name FROM merchants WHERE id = 'm-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("旧小馆")
        }
        db.query("SELECT sourceLabel FROM pantry_items WHERE id = 'p-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("老妈寄的")
        }
        // 既有发团来源行原样保留，上次记忆列默认空。
        db.query("SELECT sourceName, lastPickupPointId FROM watch_sources WHERE id = 'ws-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("旧团群")
            assertThat(cursor.isNull(1)).isTrue()
        }
        // 既有活动行原样保留，取餐点列默认空；时间来源回退人工，取餐点原文为 null。
        db.query("SELECT summary, pickupPointId, pickupPointRaw, timeSource FROM group_buy_activities WHERE id = 'a-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("旧团摘要")
            assertThat(cursor.isNull(1)).isTrue()
            assertThat(cursor.isNull(2)).isTrue()
            assertThat(cursor.getString(3)).isEqualTo("MANUAL")
        }
        // 既有订单行原样保留，取餐点列与原文列默认空。
        db.query("SELECT notes, pickupPointId, pickupPointRaw FROM group_buy_orders WHERE id = 'o-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("旧备注")
            assertThat(cursor.isNull(1)).isTrue()
            assertThat(cursor.isNull(2)).isTrue()
        }

        // 迁移后可写入新列：时间来源非空默认人工，取餐点原文可空保留。
        db.execSQL(
            "INSERT INTO group_buy_activities (id, merchantId, activityMode, channelEntryId, openAtEpochMillis, " +
                "cutoffAtEpochMillis, cutoffIsEstimated, pickupAtEpochMillis, summary, isClosed, disposition, " +
                "manuallyEdited, openLeadMinutesOverride, cutoffLeadMinutesOverride, calendarEventId, " +
                "tags, pickupPointId, pickupPointRaw, timeSource, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('a-2', 'm-1', 'CAMPUS_GROUP_MEAL', NULL, NULL, 1500, 0, 1700, '新团', 0, " +
                "'PENDING', 0, NULL, NULL, NULL, '[\"饭团\"]', NULL, '七饭天台', 'AI', 2, 2)"
        )
        db.query("SELECT pickupPointRaw, timeSource, tags FROM group_buy_activities WHERE id = 'a-2'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("七饭天台")
            assertThat(cursor.getString(1)).isEqualTo("AI")
            assertThat(cursor.getString(2)).isEqualTo("[\"饭团\"]")
        }

        // 新表为空，迁移后可写入取餐点（名称、别名、排序序号、时间戳齐全）。
        db.query("SELECT COUNT(*) FROM pickup_points").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(0)
        }
        db.execSQL(
            "INSERT INTO pickup_points (id, name, aliases, sortOrder, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('pp-1', '三饭', '[\"三饭自提点\"]', 0, 1, 1)"
        )
        db.query("SELECT name, aliases, sortOrder FROM pickup_points WHERE id = 'pp-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("三饭")
            assertThat(cursor.getString(1)).isEqualTo("[\"三饭自提点\"]")
            assertThat(cursor.getInt(2)).isEqualTo(0)
        }

        // 来源 ↔ 取餐点多对多关联表存在、初始为空，迁移后可读写。
        db.query("SELECT COUNT(*) FROM source_pickup_points").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(0)
        }
        db.execSQL(
            "INSERT INTO source_pickup_points (watchSourceId, pickupPointId) VALUES ('ws-1', 'pp-1')"
        )
        db.query("SELECT pickupPointId FROM source_pickup_points WHERE watchSourceId = 'ws-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("pp-1")
        }
        val linkColumns = mutableMapOf<String, Boolean>()
        db.query("PRAGMA table_info(`source_pickup_points`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            val notNullIdx = cursor.getColumnIndex("notnull")
            while (cursor.moveToNext()) {
                linkColumns[cursor.getString(nameIdx)] = cursor.getInt(notNullIdx) == 1
            }
        }
        assertThat(linkColumns.keys).containsExactly("watchSourceId", "pickupPointId")
        linkColumns.values.forEach { assertThat(it).isTrue() }

        val columns = mutableMapOf<String, Boolean>()
        db.query("PRAGMA table_info(`pickup_points`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            val notNullIdx = cursor.getColumnIndex("notnull")
            while (cursor.moveToNext()) {
                columns[cursor.getString(nameIdx)] = cursor.getInt(notNullIdx) == 1
            }
        }
        assertThat(columns.keys).containsExactly(
            "id", "name", "aliases", "sortOrder", "createdAtEpochMillis", "updatedAtEpochMillis",
        )
        columns.values.forEach { assertThat(it).isTrue() }
        db.close()
    }

    @Test
    fun migration20To21_retainsLegacyActivityAsAmbiguousAndAllowsSessionFields() {
        helper.createDatabase(DB_NAME_20_21, 20).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '旧小馆', '[]', 'DELIVERY', 'TO_EXPLORE', NULL, 0, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO group_buy_activities (id, merchantId, activityMode, channelEntryId, openAtEpochMillis, " +
                    "cutoffAtEpochMillis, cutoffIsEstimated, pickupAtEpochMillis, summary, isClosed, disposition, " +
                    "manuallyEdited, openLeadMinutesOverride, cutoffLeadMinutesOverride, calendarEventId, " +
                    "tags, pickupPointId, pickupPointRaw, timeSource, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('a-1', 'm-1', 'CAMPUS_GROUP_MEAL', NULL, NULL, 1000, 0, 1200, '旧团摘要', 0, " +
                    "'PENDING', 1, NULL, NULL, NULL, '[]', NULL, NULL, 'MANUAL', 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_20_21,
            21,
            true,
            CampusEatsDatabase.MIGRATION_20_21,
        )

        // 旧活动归属含糊保留：用餐日 / 用餐段 / 接龙标识为空，可订状态回退 UNKNOWN，不被默认成接单中。
        db.query(
            "SELECT mealDateEpochDay, mealSlot, bookingKey, bookingState FROM group_buy_activities WHERE id = 'a-1'"
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.isNull(0)).isTrue()
            assertThat(cursor.isNull(1)).isTrue()
            assertThat(cursor.isNull(2)).isTrue()
            assertThat(cursor.getString(3)).isEqualTo("UNKNOWN")
        }

        // 迁移后可写入场次归属与可订状态字段。
        db.execSQL(
            "INSERT INTO group_buy_activities (id, merchantId, activityMode, channelEntryId, openAtEpochMillis, " +
                "cutoffAtEpochMillis, cutoffIsEstimated, pickupAtEpochMillis, summary, isClosed, disposition, " +
                "manuallyEdited, openLeadMinutesOverride, cutoffLeadMinutesOverride, calendarEventId, " +
                "tags, pickupPointId, pickupPointRaw, timeSource, mealDateEpochDay, mealSlot, bookingKey, " +
                "bookingState, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('a-2', 'm-1', 'CAMPUS_GROUP_MEAL', NULL, NULL, 1500, 0, 1700, '新团', 0, " +
                "'PENDING', 0, NULL, NULL, NULL, '[]', NULL, NULL, 'MANUAL', 20000, 'LUNCH', 'link-x', " +
                "'ACCEPTING', 2, 2)"
        )
        db.query(
            "SELECT mealDateEpochDay, mealSlot, bookingKey, bookingState FROM group_buy_activities WHERE id = 'a-2'"
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getLong(0)).isEqualTo(20000)
            assertThat(cursor.getString(1)).isEqualTo("LUNCH")
            assertThat(cursor.getString(2)).isEqualTo("link-x")
            assertThat(cursor.getString(3)).isEqualTo("ACCEPTING")
        }
        db.close()
    }

    @Test
    fun migration21To22_backfillsActivityPrimaryPointIntoLinksAndKeepsOrderReferences() {
        helper.createDatabase(DB_NAME_21_22, 21).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '旧小馆', '[]', 'CAMPUS_GROUP_MEAL', 'TO_EXPLORE', NULL, 0, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO pickup_points (id, name, aliases, sortOrder, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('pp-1', '三饭', '[]', 0, 1, 1)"
            )
            execSQL(
                "INSERT INTO group_buy_activities (id, merchantId, activityMode, channelEntryId, openAtEpochMillis, " +
                    "cutoffAtEpochMillis, cutoffIsEstimated, pickupAtEpochMillis, summary, isClosed, disposition, " +
                    "manuallyEdited, openLeadMinutesOverride, cutoffLeadMinutesOverride, calendarEventId, " +
                    "tags, pickupPointId, pickupPointRaw, timeSource, mealDateEpochDay, mealSlot, bookingKey, " +
                    "bookingState, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('a-1', 'm-1', 'CAMPUS_GROUP_MEAL', NULL, NULL, 1000, 0, 1200, '旧团摘要', 0, " +
                    "'PENDING', 1, NULL, NULL, NULL, '[]', 'pp-1', NULL, 'MANUAL', 20000, 'LUNCH', 'bk-1', " +
                    "'ACCEPTING', 1, 1)"
            )
            execSQL(
                "INSERT INTO group_buy_orders (id, activityId, items, totalPaidCents, totalManuallyOverridden, " +
                    "shipDateEpochDay, courier, origin, destinationProvince, distanceTierOverride, etaStartEpochDay, " +
                    "etaEndEpochDay, etaManuallyOverridden, calendarEventId, calendarSyncEnabled, notes, " +
                    "orderImagePaths, pickupPointId, pickupPointRaw, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('o-1', 'a-1', '[]', 1800, 1, 20000, NULL, NULL, NULL, NULL, NULL, NULL, 0, NULL, 1, " +
                    "'旧备注', '[]', 'pp-1', NULL, 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_21_22,
            22,
            true,
            CampusEatsDatabase.MIGRATION_21_22,
        )

        // 活动身份与主点引用原样保留；订单实际点引用接续。
        db.query("SELECT id, pickupPointId, pickupPointRaw FROM group_buy_activities WHERE id = 'a-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("a-1")
            assertThat(cursor.getString(1)).isEqualTo("pp-1")
            assertThat(cursor.isNull(2)).isTrue()
        }
        db.query("SELECT pickupPointId FROM group_buy_orders WHERE id = 'o-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("pp-1")
        }
        // 旧主点回填为一条活动提供点关联；关联表可读写。
        db.query("SELECT pickupPointId FROM activity_pickup_points WHERE activityId = 'a-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("pp-1")
            assertThat(cursor.moveToNext()).isFalse()
        }
        db.close()
    }

    @Test
    fun migration22To23_addsMerchantBookingWindowColumnsKeepingExistingRows() {
        // 本迁移只对 merchants 表追加两个可空窗口列，直接在 v21 库上执行 22→23 迁移验证；
        // 21→22 的活动↔取餐点多对多由相邻迁移负责，见上一个用例。
        val db = helper.createDatabase(DB_NAME_21_23, 21)
        db.execSQL(
            "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, notes, isArchived, " +
                "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('m-1', '旧小馆', '[]', 'CAMPUS_GROUP_MEAL', 'TO_EXPLORE', NULL, NULL, 0, NULL, 1, 1)"
        )
        db.execSQL(
            "INSERT INTO group_buy_activities (id, merchantId, activityMode, channelEntryId, openAtEpochMillis, " +
                "cutoffAtEpochMillis, cutoffIsEstimated, pickupAtEpochMillis, summary, isClosed, disposition, " +
                "manuallyEdited, openLeadMinutesOverride, cutoffLeadMinutesOverride, calendarEventId, " +
                "tags, pickupPointId, pickupPointRaw, timeSource, mealDateEpochDay, mealSlot, bookingKey, " +
                "bookingState, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('a-1', 'm-1', 'CAMPUS_GROUP_MEAL', NULL, NULL, 1000, 0, 1200, '旧团', 0, " +
                "'PENDING', 0, NULL, NULL, NULL, '[]', NULL, NULL, 'MANUAL', 20000, 'LUNCH', NULL, " +
                "'ACCEPTING', 1, 1)"
        )

        CampusEatsDatabase.MIGRATION_22_23.migrate(db)

        // 既有商家行与活动行原样保留。
        db.query("SELECT name FROM merchants WHERE id = 'm-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("旧小馆")
        }
        db.query("SELECT summary FROM group_buy_activities WHERE id = 'a-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("旧团")
        }

        // 两个新列可空、可读写；未配置窗口时为 NULL。
        val columns = mutableMapOf<String, Boolean>()
        db.query("PRAGMA table_info(`merchants`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            val notNullIdx = cursor.getColumnIndex("notnull")
            while (cursor.moveToNext()) {
                columns[cursor.getString(nameIdx)] = cursor.getInt(notNullIdx) == 1
            }
        }
        assertThat(columns.keys).containsAtLeast("lunchBookingWindow", "dinnerBookingWindow")
        assertThat(columns["lunchBookingWindow"]).isFalse()
        assertThat(columns["dinnerBookingWindow"]).isFalse()

        db.execSQL(
            "UPDATE merchants SET lunchBookingWindow = ?, dinnerBookingWindow = ? WHERE id = 'm-1'",
            arrayOf("{\"openMinuteOfDay\":1140,\"cutoffMinuteOfDay\":630,\"openDayOffset\":1}", null),
        )
        db.query("SELECT lunchBookingWindow, dinnerBookingWindow FROM merchants WHERE id = 'm-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).contains("1140")
            assertThat(cursor.isNull(1)).isTrue()
        }
        db.close()
    }

    @Test
    fun migration21To24_runsChainedMigrationsAndValidatesSchema() {
        // 串联校验：21→22（活动多点关联）+ 22→23（商家预订窗口）+ 23→24（关注/提醒列）必须能一次性
        // 升到当前版本，且结果与 24.json 一致（validateDroppedTables = true 会逐表比对）。
        helper.createDatabase(DB_NAME_21_24_CHAIN, 21).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, notes, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '旧小馆', '[]', 'CAMPUS_GROUP_MEAL', 'TO_EXPLORE', NULL, NULL, 0, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO pickup_points (id, name, aliases, sortOrder, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('pp-1', '三饭', '[]', 0, 1, 1)"
            )
            execSQL(
                "INSERT INTO group_buy_activities (id, merchantId, activityMode, channelEntryId, openAtEpochMillis, " +
                    "cutoffAtEpochMillis, cutoffIsEstimated, pickupAtEpochMillis, summary, isClosed, disposition, " +
                    "manuallyEdited, openLeadMinutesOverride, cutoffLeadMinutesOverride, calendarEventId, " +
                    "tags, pickupPointId, pickupPointRaw, timeSource, mealDateEpochDay, mealSlot, bookingKey, " +
                    "bookingState, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('a-1', 'm-1', 'CAMPUS_GROUP_MEAL', NULL, NULL, 1000, 0, 1200, '旧团', 0, " +
                    "'PENDING', 0, NULL, NULL, NULL, '[]', 'pp-1', NULL, 'MANUAL', 20000, 'LUNCH', NULL, " +
                    "'ACCEPTING', 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_21_24_CHAIN,
            24,
            true,
            CampusEatsDatabase.MIGRATION_21_22,
            CampusEatsDatabase.MIGRATION_22_23,
            CampusEatsDatabase.MIGRATION_23_24,
        )

        db.query("SELECT pickupPointId FROM activity_pickup_points WHERE activityId = 'a-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("pp-1")
        }
        db.query("SELECT name, lunchBookingWindow FROM merchants WHERE id = 'm-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("旧小馆")
            assertThat(cursor.isNull(1)).isTrue()
        }
        db.query("SELECT followed, reminderAtEpochMillis FROM group_buy_activities WHERE id = 'a-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(0)
            assertThat(cursor.isNull(1)).isTrue()
        }
        db.close()
    }

    @Test
    fun migration23To24_addsFollowAndReminderColumnsWithSafeDefaults() {
        val db = helper.createDatabase(DB_NAME_23_24, 21)
        db.execSQL(
            "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('m-1', '旧吐司店', '[]', 'ONLINE_BAKERY', 'TO_EXPLORE', NULL, 0, NULL, 1, 1)"
        )
        db.execSQL(
            "INSERT INTO group_buy_activities (id, merchantId, activityMode, channelEntryId, openAtEpochMillis, " +
                "cutoffAtEpochMillis, cutoffIsEstimated, pickupAtEpochMillis, summary, isClosed, disposition, " +
                "manuallyEdited, tags, timeSource, bookingState, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('a-1', 'm-1', 'ONLINE_GROUP_BUY', NULL, NULL, NULL, 0, NULL, '旧预告', 0, " +
                "'PENDING', 0, '[]', 'MANUAL', 'UNKNOWN', 1, 1)"
        )

        CampusEatsDatabase.MIGRATION_23_24.migrate(db)

        db.query("SELECT followed, reminderAtEpochMillis FROM group_buy_activities WHERE id = 'a-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(0)
            assertThat(cursor.isNull(1)).isTrue()
        }
        // 迁移后可写入新关注标记与绝对提醒时刻。
        db.execSQL(
            "UPDATE group_buy_activities SET followed = 1, reminderAtEpochMillis = 1760000000000 WHERE id = 'a-1'"
        )
        db.query("SELECT followed, reminderAtEpochMillis FROM group_buy_activities WHERE id = 'a-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(1)
            assertThat(cursor.getLong(1)).isEqualTo(1760000000000L)
        }
        db.close()
    }

    @Test
    fun migration24To25_allowsUnassignedMealAndAddsMerchantSchedule() {
        val db = helper.createDatabase(DB_NAME_24_25, 24)
        db.execSQL(
            "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, isArchived, " +
                "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('m-1', '旧黄焖鸡', '[]', 'CAMPUS_GROUP_MEAL', 'TO_EXPLORE', NULL, 0, NULL, 1, 1)"
        )
        db.execSQL(
            "INSERT INTO meal_records (id, merchantId, channelEntryId, eatenAtEpochMillis, mealSlot, " +
                "itemNames, paidPriceCents, couponNote, sentiment, reviewNote, photoPaths, " +
                "excludeFromTasteProfile, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('r-1', 'm-1', NULL, 1760000000000, 'LUNCH', '[]', 1800, NULL, NULL, NULL, " +
                "'[]', 0, 1, 1)"
        )

        CampusEatsDatabase.MIGRATION_24_25.migrate(db)

        // 旧行按原绑定原样保留，商家名快照留空。
        db.query(
            "SELECT merchantId, merchantNameSnapshot, eatenAtEpochMillis, paidPriceCents " +
                "FROM meal_records WHERE id = 'r-1'"
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("m-1")
            assertThat(cursor.isNull(1)).isTrue()
            assertThat(cursor.getLong(2)).isEqualTo(1760000000000L)
            assertThat(cursor.getLong(3)).isEqualTo(1800L)
        }
        // 迁移后可写入未归属餐（商家为空 + 纯文本快照）。
        db.execSQL(
            "INSERT INTO meal_records (id, merchantId, channelEntryId, eatenAtEpochMillis, mealSlot, " +
                "itemNames, paidPriceCents, couponNote, sentiment, reviewNote, photoPaths, " +
                "excludeFromTasteProfile, merchantNameSnapshot, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('r-2', NULL, NULL, 1760000001000, NULL, '[]', NULL, NULL, NULL, NULL, '[]', 0, " +
                "'楼下小摊', 2, 2)"
        )
        db.query("SELECT merchantId, merchantNameSnapshot FROM meal_records WHERE id = 'r-2'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.isNull(0)).isTrue()
            assertThat(cursor.getString(1)).isEqualTo("楼下小摊")
        }
        // 商家补出摊节奏（存量常驻回填）与当日出摊标记（默认未标记）。
        db.query("SELECT name, schedule, openOnEpochDay FROM merchants WHERE id = 'm-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("旧黄焖鸡")
            assertThat(cursor.getString(1)).isEqualTo("PERMANENT")
            assertThat(cursor.isNull(2)).isTrue()
        }
        db.close()
    }

    @Test
    fun migration21To27_runsChainedMigrationsAndValidatesSchema() {
        // 串联校验：21→22→23→24→25→26→27 必须能一次性升到当前版本，且结果与 27.json 一致。
        helper.createDatabase(DB_NAME_21_25_CHAIN, 21).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, notes, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '旧小馆', '[]', 'CAMPUS_GROUP_MEAL', 'TO_EXPLORE', NULL, NULL, 0, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO meal_records (id, merchantId, channelEntryId, eatenAtEpochMillis, mealSlot, " +
                    "itemNames, paidPriceCents, couponNote, sentiment, reviewNote, photoPaths, " +
                    "excludeFromTasteProfile, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('r-1', 'm-1', NULL, 1760000000000, 'LUNCH', '[]', 1800, NULL, NULL, NULL, " +
                    "'[]', 0, 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_21_25_CHAIN,
            27,
            true,
            CampusEatsDatabase.MIGRATION_21_22,
            CampusEatsDatabase.MIGRATION_22_23,
            CampusEatsDatabase.MIGRATION_23_24,
            CampusEatsDatabase.MIGRATION_24_25,
            CampusEatsDatabase.MIGRATION_25_26,
            CampusEatsDatabase.MIGRATION_26_27,
        )

        db.query("SELECT merchantId, merchantNameSnapshot FROM meal_records WHERE id = 'r-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("m-1")
            assertThat(cursor.isNull(1)).isTrue()
        }
        db.query("SELECT schedule, openOnEpochDay FROM merchants WHERE id = 'm-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("PERMANENT")
            assertThat(cursor.isNull(1)).isTrue()
        }
        db.close()
    }

    @Test
    fun migration26To27_addsCaptureLeadActivityIdKeepingExistingRows() {
        // 26→27：线索补「归入活动」关联列；存量线索该列为空，其余字段一字不动。
        helper.createDatabase(DB_NAME_26_27, 26).apply {
            execSQL(
                "INSERT INTO capture_leads (id, source, rawText, imageUri, merchantId, candidateMerchantName, " +
                    "matchTier, candidateMerchantIds, status, slots, hitKeyword, hitOrigin, hitCategory, " +
                    "createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('lead-1', 'NOTIFICATION', '接龙 12.20 午餐', NULL, 'm-1', '旧小馆', 'ALIAS', '[]', " +
                    "'PENDING', '[]', '接龙', 'GLOBAL', 'OPEN', 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_26_27,
            27,
            true,
            CampusEatsDatabase.MIGRATION_26_27,
        )

        db.query(
            "SELECT id, status, hitKeyword, hitCategory, activityId FROM capture_leads WHERE id = 'lead-1'"
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("lead-1")
            assertThat(cursor.getString(1)).isEqualTo("PENDING")
            assertThat(cursor.getString(2)).isEqualTo("接龙")
            assertThat(cursor.getString(3)).isEqualTo("OPEN")
            assertThat(cursor.isNull(4)).isTrue()
        }
        // 新列可写入关联场次，供自动捕获 / 抑制 / 人工转化回溯。
        db.execSQL("UPDATE capture_leads SET activityId = 'a-9' WHERE id = 'lead-1'")
        db.query("SELECT activityId FROM capture_leads WHERE id = 'lead-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("a-9")
        }
        db.close()
    }

    @Test
    fun migration27To28_backfillsLegacyKeywordsIntoTriggerConditionsAndKeepsConfig() {
        // 27→28：来源补触发闸门与解析方式；存量来源回填「按条件触发 + 纯本地」，旧开团 / 停接 /
        // 屏蔽词与历史忽略词归一化后转入触发词；既有群名 / 类型 / 屏蔽词 / 启停态一字不动，
        // 不产生外发，也不重复建活动。
        helper.createDatabase(DB_NAME_27_28, 27).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, notes, schedule, " +
                    "openOnEpochDay, isArchived, deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '旧小馆', '[]', 'CAMPUS_GROUP_MEAL', 'TO_EXPLORE', NULL, NULL, 'PERMANENT', " +
                    "NULL, 0, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO watch_sources (id, merchantId, sourceName, sourceType, enabled, ignoredKeywords, " +
                    "keywordList, signalCreatesActivity, lastPickupPointId, createdAtEpochMillis) " +
                    "VALUES ('ws-1', 'm-1', '旧福利群', 'GROUP_CHAT', 1, '[\"广告\"]', " +
                    "'{\"open\":[\"开团\"],\"stop\":[],\"block\":[]}', 0, NULL, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_27_28,
            28,
            true,
            CampusEatsDatabase.MIGRATION_27_28,
        )

        db.query(
            "SELECT sourceName, sourceType, enabled, triggerMode, triggerAtAll, triggerSenders, " +
                "triggerAttachments, triggerKeywords, parseMode, keywordList FROM watch_sources WHERE id = 'ws-1'"
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("旧福利群")
            assertThat(cursor.getString(1)).isEqualTo("GROUP_CHAT")
            assertThat(cursor.getInt(2)).isEqualTo(1)
            // 迁移默认值：按条件触发 + 纯本地识别；发送人 / 附件条件为空，旧关键词转入触发词。
            assertThat(cursor.getString(3)).isEqualTo("CONDITIONAL")
            assertThat(cursor.getInt(4)).isEqualTo(0)
            assertThat(cursor.getString(5)).isEqualTo("[]")
            assertThat(cursor.getString(6)).isEqualTo("[]")
            assertThat(cursor.getString(7)).contains("开团")
            assertThat(cursor.getString(7)).contains("广告")
            assertThat(cursor.getString(8)).isEqualTo("LOCAL_ONLY")
            assertThat(cursor.getString(9)).contains("开团")
        }
        // 新列可写入触发配置，供后续按条件触发 / AI 托管使用。
        db.execSQL(
            "UPDATE watch_sources SET triggerMode = 'ANY_NOTIFICATION', triggerAtAll = 1, " +
                "triggerSenders = '[\"客服小王\"]', parseMode = 'AI_HOSTED' WHERE id = 'ws-1'"
        )
        db.query("SELECT triggerMode, triggerAtAll, parseMode FROM watch_sources WHERE id = 'ws-1'")
            .use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getString(0)).isEqualTo("ANY_NOTIFICATION")
                assertThat(cursor.getInt(1)).isEqualTo(1)
                assertThat(cursor.getString(2)).isEqualTo("AI_HOSTED")
            }
        db.close()
    }

    @Test
    fun migration28To29_addsEgressAuditAndTokenUsageTablesWithoutTouchingExistingData() {
        // 28→29：新增 AI 外发审计日志表（7 天滚动）与按次 Token 用量表；既有商家 / 来源数据原样保留。
        helper.createDatabase(DB_NAME_28_29, 28).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, notes, schedule, " +
                    "openOnEpochDay, isArchived, deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '旧小馆', '[]', 'CAMPUS_GROUP_MEAL', 'TO_EXPLORE', NULL, NULL, 'PERMANENT', " +
                    "NULL, 0, NULL, 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_28_29,
            29,
            true,
            CampusEatsDatabase.MIGRATION_28_29,
        )

        db.query("SELECT name FROM merchants WHERE id = 'm-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("旧小馆")
        }
        db.query("SELECT COUNT(*) FROM ai_egress_audit_logs").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(0)
        }
        db.query("SELECT COUNT(*) FROM ai_token_usage_records").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(0)
        }
        // 新表列结构可写入：审计行与用量行各插一条。
        db.execSQL(
            "INSERT INTO ai_egress_audit_logs (id, createdAtEpochMillis, module, sourceLabel, redacted, " +
                "summary, outcome, modelResult, promptTokens, completionTokens, totalTokens) " +
                "VALUES ('a-1', 1, 'MANUAL_TEXT', '手动导入', 1, '摘要', 'SUCCESS', 'RECOMMEND', 3, 2, 5)"
        )
        db.execSQL(
            "INSERT INTO ai_token_usage_records (id, epochMillis, module, promptTokens, completionTokens, totalTokens) " +
                "VALUES ('u-1', 1, 'MANUAL_TEXT', 3, 2, 5)"
        )
        db.query("SELECT totalTokens FROM ai_token_usage_records WHERE id = 'u-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(5)
        }
        db.close()
    }

    @Test
    fun migration29To30_addsSuspectedRulesTableAndRuleNoteColumn() {
        // 29→30：新增商家 AI 推测规律表（类别 / 可读文本 / ACTIVE·IGNORED / 水位线）与商家发团规律说明列；
        // 既有商家与来源数据原样保留，不回填、不猜测。
        helper.createDatabase(DB_NAME_29_30, 29).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, notes, schedule, " +
                    "openOnEpochDay, isArchived, deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '旧小馆', '[]', 'CAMPUS_GROUP_MEAL', 'TO_EXPLORE', NULL, NULL, 'PERMANENT', " +
                    "NULL, 0, NULL, 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_29_30,
            30,
            true,
            CampusEatsDatabase.MIGRATION_29_30,
        )

        // 既有商家行原样保留；发团规律说明列迁移后为空。
        db.query("SELECT name, ruleNote FROM merchants WHERE id = 'm-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("旧小馆")
            assertThat(cursor.isNull(1)).isTrue()
        }
        db.query("SELECT COUNT(*) FROM merchant_suspected_rules").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(0)
        }
        // 新表可写入：ACTIVE 推测规律携带类别与上次提炼水位线。
        db.execSQL(
            "INSERT INTO merchant_suspected_rules (id, merchantId, category, text, status, " +
                "watermarkEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('r-1', 'm-1', 'WEEKDAY', '周三不出摊', 'ACTIVE', 1760000000000, 1, 1)"
        )
        db.query("SELECT category, text, status, watermarkEpochMillis FROM merchant_suspected_rules WHERE id = 'r-1'")
            .use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getString(0)).isEqualTo("WEEKDAY")
                assertThat(cursor.getString(1)).isEqualTo("周三不出摊")
                assertThat(cursor.getString(2)).isEqualTo("ACTIVE")
                assertThat(cursor.getLong(3)).isEqualTo(1760000000000L)
            }
        // 列齐全与可空性：水位线可空，其余业务列非空。
        val columns = mutableMapOf<String, Boolean>()
        db.query("PRAGMA table_info(`merchant_suspected_rules`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            val notNullIdx = cursor.getColumnIndex("notnull")
            while (cursor.moveToNext()) {
                columns[cursor.getString(nameIdx)] = cursor.getInt(notNullIdx) == 1
            }
        }
        assertThat(columns.keys).containsExactly(
            "id", "merchantId", "category", "text", "status",
            "watermarkEpochMillis", "createdAtEpochMillis", "updatedAtEpochMillis",
        )
        listOf("id", "merchantId", "category", "text", "status", "createdAtEpochMillis", "updatedAtEpochMillis")
            .forEach { column -> assertThat(columns[column]).isTrue() }
        assertThat(columns["watermarkEpochMillis"]).isFalse()
        db.close()
    }

    @Test
    fun migration30To31_addsDurableInboxTableWithoutTouchingExistingData() {
        // 30→31：新增持久化通知短期收件箱表（48h TTL 队列 + 退避重试）；既有商家数据原样保留。
        helper.createDatabase(DB_NAME_30_31, 30).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, notes, schedule, " +
                    "openOnEpochDay, isArchived, deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '旧小馆', '[]', 'CAMPUS_GROUP_MEAL', 'TO_EXPLORE', NULL, NULL, 'PERMANENT', " +
                    "NULL, 0, NULL, 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_30_31,
            31,
            true,
            CampusEatsDatabase.MIGRATION_30_31,
        )

        db.query("SELECT name FROM merchants WHERE id = 'm-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("旧小馆")
        }
        db.query("SELECT COUNT(*) FROM durable_inbox").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(0)
        }
        // 新表列结构可写入：插入一条待处理条目并回读状态与 TTL 时刻。
        db.execSQL(
            "INSERT INTO durable_inbox (id, sourceKey, merchantId, rawBody, receivedAt, status, retryCount, " +
                "nextRetryAt, expiresAt, channelTarget, isOwnMessage) " +
                "VALUES ('i-1', '甜品团', NULL, '开团消息', 1, 'PENDING', 0, NULL, 172800000, NULL, 0)"
        )
        db.query("SELECT status, retryCount, expiresAt FROM durable_inbox WHERE id = 'i-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("PENDING")
            assertThat(cursor.getInt(1)).isEqualTo(0)
            assertThat(cursor.getLong(2)).isEqualTo(172800000)
        }
        db.close()
    }

    @Test
    fun migration31To32_addsLearningSampleTableWithoutTouchingExistingData() {
        // 31→32：新增商家学习反馈样本表（五类事件 / AI 快照 JSON / 最终值摘要 / 高权重 / 消费标记）；
        // 既有商家、AI 推测规律与持久化收件箱原样保留，不回填、不猜测。
        helper.createDatabase(DB_NAME_31_32, 31).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, notes, schedule, " +
                    "openOnEpochDay, isArchived, deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '旧小馆', '[]', 'CAMPUS_GROUP_MEAL', 'TO_EXPLORE', NULL, NULL, 'PERMANENT', " +
                    "NULL, 0, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO merchant_suspected_rules (id, merchantId, category, text, status, " +
                    "watermarkEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('r-1', 'm-1', 'WEEKDAY', '周三不出摊', 'ACTIVE', 1760000000000, 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_31_32,
            32,
            true,
            CampusEatsDatabase.MIGRATION_31_32,
        )

        // 既有商家与推测规律原样保留。
        db.query("SELECT name FROM merchants WHERE id = 'm-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("旧小馆")
        }
        db.query("SELECT text FROM merchant_suspected_rules WHERE id = 'r-1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("周三不出摊")
        }
        db.query("SELECT COUNT(*) FROM merchant_learning_samples").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(0)
        }
        // 新表可写入：编辑修正样本携带高权重与未消费标记。
        db.execSQL(
            "INSERT INTO merchant_learning_samples (id, merchantId, eventType, aiSnapshotJson, finalSummary, " +
                "diffSummary, highWeight, consumed, createdAtEpochMillis, updatedAtEpochMillis) " +
                "VALUES ('s-1', 'm-1', 'USER_EDIT_CORRECTION', '{\"summary\":\"AI 摘要\"}', '用户最终摘要', " +
                "'截单时间', 1, 0, 1, 1)"
        )
        db.query(
            "SELECT eventType, finalSummary, diffSummary, highWeight, consumed FROM merchant_learning_samples WHERE id = 's-1'"
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("USER_EDIT_CORRECTION")
            assertThat(cursor.getString(1)).isEqualTo("用户最终摘要")
            assertThat(cursor.getString(2)).isEqualTo("截单时间")
            assertThat(cursor.getInt(3)).isEqualTo(1)
            assertThat(cursor.getInt(4)).isEqualTo(0)
        }
        // 列齐全与可空性：最终值 / 差值可空，其余业务列非空。
        val columns = mutableMapOf<String, Boolean>()
        db.query("PRAGMA table_info(`merchant_learning_samples`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            val notNullIdx = cursor.getColumnIndex("notnull")
            while (cursor.moveToNext()) {
                columns[cursor.getString(nameIdx)] = cursor.getInt(notNullIdx) == 1
            }
        }
        assertThat(columns.keys).containsExactly(
            "id", "merchantId", "eventType", "aiSnapshotJson", "finalSummary", "diffSummary",
            "highWeight", "consumed", "createdAtEpochMillis", "updatedAtEpochMillis",
        )
        listOf("id", "merchantId", "eventType", "aiSnapshotJson", "highWeight", "consumed",
            "createdAtEpochMillis", "updatedAtEpochMillis").forEach { column ->
            assertThat(columns[column]).isTrue()
        }
        assertThat(columns["finalSummary"]).isFalse()
        assertThat(columns["diffSummary"]).isFalse()
        db.close()
    }

    @Test
    fun migration33To34_addsActualPickupColumnsAndMerchantPickupPointsKeepingExistingRows() {
        helper.createDatabase(DB_NAME_33_34, 33).apply {
            execSQL(
                "INSERT INTO merchants (id, name, aliases, supplyMode, stance, noteUrl, notes, ruleNote, " +
                    "lunchBookingWindow, dinnerBookingWindow, schedule, openOnEpochDay, isArchived, " +
                    "deletedAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('m-1', '旧小馆', '[]', 'CAMPUS_GROUP_MEAL', 'TO_EXPLORE', NULL, NULL, NULL, " +
                    "NULL, NULL, 'PERMANENT', NULL, 0, NULL, 1, 1)"
            )
            execSQL(
                "INSERT INTO pickup_points (id, name, aliases, sortOrder, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('pp-1', '三饭', '[]', 0, 1, 1)"
            )
            execSQL(
                "INSERT INTO group_buy_activities (id, merchantId, activityMode, channelEntryId, openAtEpochMillis, " +
                    "cutoffAtEpochMillis, cutoffIsEstimated, pickupAtEpochMillis, summary, isClosed, disposition, " +
                    "manuallyEdited, openLeadMinutesOverride, cutoffLeadMinutesOverride, calendarEventId, " +
                    "tags, pickupPointId, pickupPointRaw, timeSource, mealDateEpochDay, mealSlot, bookingKey, " +
                    "bookingState, followed, reminderAtEpochMillis, createdAtEpochMillis, updatedAtEpochMillis) " +
                    "VALUES ('a-1', 'm-1', 'CAMPUS_GROUP_MEAL', NULL, 1000, 2000, 0, 3000, '旧午团', 0, " +
                    "'PENDING', 0, NULL, NULL, NULL, '[]', 'pp-1', NULL, 'MANUAL', 20000, 'LUNCH', NULL, " +
                    "'ACCEPTING', 0, NULL, 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            DB_NAME_33_34,
            34,
            true,
            CampusEatsDatabase.MIGRATION_33_34,
        )

        db.query(
            "SELECT summary, pickupPointId, actualPickupPointId, pickupNote FROM group_buy_activities WHERE id = 'a-1'"
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("旧午团")
            assertThat(cursor.getString(1)).isEqualTo("pp-1")
            assertThat(cursor.isNull(2)).isTrue()
            assertThat(cursor.isNull(3)).isTrue()
        }

        db.execSQL(
            "UPDATE group_buy_activities SET actualPickupPointId = 'pp-1', pickupNote = '少辣多饭' WHERE id = 'a-1'"
        )
        db.query(
            "SELECT actualPickupPointId, pickupNote FROM group_buy_activities WHERE id = 'a-1'"
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("pp-1")
            assertThat(cursor.getString(1)).isEqualTo("少辣多饭")
        }

        db.execSQL(
            "INSERT INTO merchant_pickup_points (merchantId, pickupPointId, sortOrder) VALUES ('m-1', 'pp-1', 0)"
        )
        db.query(
            "SELECT pickupPointId, sortOrder FROM merchant_pickup_points WHERE merchantId = 'm-1'"
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getString(0)).isEqualTo("pp-1")
            assertThat(cursor.getInt(1)).isEqualTo(0)
        }
        db.close()
    }

    private companion object {
        const val DB_NAME = "migration-7-8-test"
        const val DB_NAME_8_9 = "migration-8-9-test"
        const val DB_NAME_9_10 = "migration-9-10-test"
        const val DB_NAME_10_11 = "migration-10-11-test"
        const val DB_NAME_11_12 = "migration-11-12-test"
        const val DB_NAME_12_13 = "migration-12-13-test"
        const val DB_NAME_13_14 = "migration-13-14-test"
        const val DB_NAME_14_15 = "migration-14-15-test"
        const val DB_NAME_13_15 = "migration-13-15-test"
        const val DB_NAME_15_16 = "migration-15-16-test"
        const val DB_NAME_16_17 = "migration-16-17-test"
        const val DB_NAME_17_18 = "migration-17-18-test"
        const val DB_NAME_18_19 = "migration-18-19-test"
        const val DB_NAME_19_20 = "migration-19-20-test"
        const val DB_NAME_20_21 = "migration-20-21-test"
        const val DB_NAME_21_22 = "migration-21-22-test"
        const val DB_NAME_21_23 = "migration-21-23-test"
        const val DB_NAME_21_24_CHAIN = "migration-21-24-chain-test"
        const val DB_NAME_23_24 = "migration-23-24-test"
        const val DB_NAME_24_25 = "migration-24-25-test"
        const val DB_NAME_21_25_CHAIN = "migration-21-25-chain-test"
        const val DB_NAME_26_27 = "migration-26-27-test"
        const val DB_NAME_27_28 = "migration-27-28-test"
        const val DB_NAME_28_29 = "migration-28-29-test"
        const val DB_NAME_29_30 = "migration-29-30-test"
        const val DB_NAME_30_31 = "migration-30-31-test"
        const val DB_NAME_31_32 = "migration-31-32-test"
        const val DB_NAME_33_34 = "migration-33-34-test"
    }
}
