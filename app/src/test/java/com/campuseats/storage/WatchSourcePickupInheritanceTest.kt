package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.RoomConverters
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WatchSourcePickupInheritanceTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var pickupPoints: PickupPointRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        watchSources = WatchSourceRepository(database, clock)
        pickupPoints = PickupPointRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun merchantDefaultPoints_persistDedupOrder_andSurviveMerchantProfileUpdate() = runTest {
        val m = merchants.createQuickMerchant("商家A", SupplyMode.CAMPUS_GROUP_MEAL)
        pickupPoints.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-2", name = "南门"))

        merchants.replaceDefaultPickupPointIds(m.merchant.id, listOf("pp-2", "pp-1", "pp-2", " "))

        val hydrated = merchants.getMerchant(m.merchant.id)!!
        assertThat(hydrated.merchant.defaultPickupPointIds).containsExactly("pp-2", "pp-1").inOrder()
        assertThat(merchants.observeMerchant(m.merchant.id).first()!!.merchant.defaultPickupPointIds)
            .containsExactly("pp-2", "pp-1").inOrder()

        // 更新商家基本资料或再次 createMerchant(id=...) 均保留既有默认取餐点关联。
        val updated = merchants.updateMerchant(
            MerchantDraft(
                id = m.merchant.id,
                name = "商家A改名",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        assertThat(updated.merchant.defaultPickupPointIds).containsExactly("pp-2", "pp-1").inOrder()
    }

    @Test
    fun watchSource_inheritsMerchantDefaultPointsWhenOwnIsEmpty_andOverridesWhenNonEmpty() = runTest {
        val m = merchants.createQuickMerchant("商家A", SupplyMode.CAMPUS_GROUP_MEAL)
        pickupPoints.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-2", name = "南门"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-3", name = "东门"))
        merchants.replaceDefaultPickupPointIds(m.merchant.id, listOf("pp-1", "pp-2"))

        val inheritingSource = watchSources.save(
            merchantId = m.merchant.id,
            sourceName = "默认继承群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = emptyList(),
        )
        val overridingSource = watchSources.save(
            merchantId = m.merchant.id,
            sourceName = "独立覆盖群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = listOf("pp-3"),
        )

        assertThat(watchSources.listOwnPointIds(inheritingSource.id)).isEmpty()
        assertThat(watchSources.isUsingMerchantDefaultPoints(inheritingSource.id)).isTrue()
        assertThat(watchSources.listSupportedPointIds(inheritingSource.id)).containsExactly("pp-1", "pp-2")
        assertThat(watchSources.listSupportedPoints(inheritingSource.id).map { it.id })
            .containsExactly("pp-1", "pp-2").inOrder()

        assertThat(watchSources.listOwnPointIds(overridingSource.id)).containsExactly("pp-3")
        assertThat(watchSources.isUsingMerchantDefaultPoints(overridingSource.id)).isFalse()
        assertThat(watchSources.listSupportedPointIds(overridingSource.id)).containsExactly("pp-3")
        assertThat(watchSources.listSupportedPoints(overridingSource.id).map { it.id })
            .containsExactly("pp-3")

        // 清空覆盖后恢复继承商家默认。
        watchSources.replaceSupportedPointIds(overridingSource.id, emptyList())
        assertThat(watchSources.isUsingMerchantDefaultPoints(overridingSource.id)).isTrue()
        assertThat(watchSources.listSupportedPoints(overridingSource.id).map { it.id })
            .containsExactly("pp-1", "pp-2").inOrder()
    }

    @Test
    fun bookingWindowRule_pickupMinuteOfDay_validationFormattingAndConverterRoundTrip() {
        val standalonePickup = BookingWindowRule(
            id = "r-pickup",
            slot = CampusMealSlot.LUNCH,
            openMinuteOfDay = null,
            cutoffMinuteOfDay = null,
            pickupMinuteOfDay = 12 * 60 + 15,
        )
        assertThat(standalonePickup.isConfigured).isTrue()
        assertThat(standalonePickup.validatePickupAfterCutoff()).isNull()
        assertThat(describeRule(standalonePickup)).isEqualTo("午餐 · 取餐 12:15")

        val invalidRule = BookingWindowRule(
            id = "r-bad",
            slot = CampusMealSlot.DINNER,
            openMinuteOfDay = 14 * 60,
            cutoffMinuteOfDay = 17 * 60,
            pickupMinuteOfDay = 16 * 60 + 30,
        )
        assertThat(invalidRule.validatePickupAfterCutoff()).isEqualTo("常规取餐时刻不能早于截单时刻")

        val validFull = invalidRule.copy(pickupMinuteOfDay = 18 * 60)
        assertThat(validFull.validatePickupAfterCutoff()).isNull()
        assertThat(describeRule(validFull)).isEqualTo("晚餐 14:00 开订 → 17:00 截单 · 取餐 18:00")

        // RoomConverters 往返保留 pickupMinuteOfDay，旧 JSON 缺省键默认 null。
        val converters = RoomConverters()
        val encoded = converters.fromRulesEnvelope(BookingWindowRulesEnvelope(listOf(validFull)))
        val decoded = converters.toRulesEnvelope(encoded)
        assertThat(decoded?.rules?.single()?.pickupMinuteOfDay).isEqualTo(18 * 60)

        val legacyJson = """{"rules":[{"id":"r-old","slot":"LUNCH","openMinuteOfDay":540,"cutoffMinuteOfDay":660}]}"""
        val decodedLegacy = converters.toRulesEnvelope(legacyJson)
        assertThat(decodedLegacy?.rules?.single()?.pickupMinuteOfDay).isNull()
    }
}
