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

    private companion object {
        const val DB_NAME = "migration-7-8-test"
    }
}
