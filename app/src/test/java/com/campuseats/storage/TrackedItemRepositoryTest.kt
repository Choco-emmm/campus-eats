package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TrackedItemRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var tracked: TrackedItemRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        tracked = TrackedItemRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun merchant(name: String = "辛拉面品牌"): String {
        val profile = merchants.createMerchant(
            MerchantDraft(
                name = name,
                supplyMode = SupplyMode.RETAIL_BRAND,
                channels = emptyList(),
            )
        )
        return profile.merchant.id
    }

    private fun draft(
        merchantId: String,
        itemName: String,
        tag: TrackedItemTag = TrackedItemTag.WANT_TO_TRY,
        note: String? = null,
        id: String? = null,
    ): TrackedItemDraft = TrackedItemDraft(
        id = id,
        merchantId = merchantId,
        itemName = itemName,
        tag = tag,
        targetPriceNote = note,
    )

    @Test
    fun upsert_persistsNameTagAndOptionalPriceNote() = runTest {
        val mid = merchant()

        val saved = tracked.upsert(draft(mid, "辛拉面", TrackedItemTag.STAPLE, "囤到 5 元以内"))

        val all = tracked.observeAll().first()
        assertThat(all).hasSize(1)
        assertThat(saved.merchantId).isEqualTo(mid)
        assertThat(saved.itemName).isEqualTo("辛拉面")
        assertThat(saved.tag).isEqualTo(TrackedItemTag.STAPLE)
        assertThat(saved.targetPriceNote).isEqualTo("囤到 5 元以内")
        assertThat(saved.createdAtEpochMillis).isEqualTo(clock.nowEpochMillis())
    }

    @Test
    fun upsert_sameMerchantSameName_mergesIntoExistingRecord() = runTest {
        val mid = merchant()
        tracked.upsert(draft(mid, "辛拉面", TrackedItemTag.WANT_TO_TRY))

        tracked.upsert(draft(mid, " 辛拉面 ", TrackedItemTag.AVOID, "太咸"))

        val all = tracked.observeAll().first()
        assertThat(all).hasSize(1)
        val record = all.first()
        assertThat(record.tag).isEqualTo(TrackedItemTag.AVOID)
        assertThat(record.targetPriceNote).isEqualTo("太咸")
    }

    @Test
    fun setTag_switchesStatus() = runTest {
        val mid = merchant()
        val saved = tracked.upsert(draft(mid, "辣白菜", TrackedItemTag.WANT_TO_TRY))

        val updated = tracked.setTag(saved.id, TrackedItemTag.STAPLE)

        assertThat(updated.tag).isEqualTo(TrackedItemTag.STAPLE)
        val reloaded = tracked.observeAll().first().first()
        assertThat(reloaded.tag).isEqualTo(TrackedItemTag.STAPLE)
    }

    @Test
    fun updateTargetPriceNote_setsAndClearsNote() = runTest {
        val mid = merchant()
        val saved = tracked.upsert(draft(mid, "年糕", note = "9.9 两包"))

        val cleared = tracked.updateTargetPriceNote(saved.id, "   ")
        assertThat(cleared.targetPriceNote).isNull()

        val updated = tracked.updateTargetPriceNote(saved.id, " 8 元以内 ")
        assertThat(updated.targetPriceNote).isEqualTo("8 元以内")
    }

    @Test
    fun stapleFromPantry_createsStaple_andExistingUpgradesWithoutDuplicate() = runTest {
        val mid = merchant()
        val first = tracked.stapleFromPantry(mid, "冷冻贝果")
        assertThat(first.tag).isEqualTo(TrackedItemTag.STAPLE)

        // 先记成想买，耗尽后一键加入常回购：升格既有记录，不新增重复行。
        val mid2 = merchant("第二家")
        val wish = tracked.upsert(draft(mid2, "黑芝麻糊", TrackedItemTag.WANT_TO_TRY))
        val upgraded = tracked.stapleFromPantry(mid2, "黑芝麻糊")

        assertThat(upgraded.id).isEqualTo(wish.id)
        assertThat(upgraded.tag).isEqualTo(TrackedItemTag.STAPLE)
        assertThat(tracked.observeAll().first()).hasSize(2)
    }

    @Test
    fun observeForMerchant_onlyReturnsThatMerchantsItems() = runTest {
        val a = merchant("商家A")
        val b = merchant("商家B")
        tracked.upsert(draft(a, "A 的单品"))
        tracked.upsert(draft(b, "B 的单品"))

        val forA = tracked.observeForMerchant(a).first()
        assertThat(forA.map { it.merchantId }).containsExactly(a)
        assertThat(forA.first().itemName).isEqualTo("A 的单品")
    }

    @Test
    fun upsert_rejectsUnknownMerchantBlankName() = runTest {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { tracked.upsert(draft("missing-merchant", "贝果")) }
        }
        val mid = merchant()
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { tracked.upsert(draft(mid, "   ")) }
        }
    }

    @Test
    fun delete_removesRecord() = runTest {
        val mid = merchant()
        val saved = tracked.upsert(draft(mid, "鱼饼"))

        tracked.delete(saved.id)

        assertThat(tracked.observeAll().first()).isEmpty()
    }
}
