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
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CaptureLeadRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var repository: CaptureLeadRepository

    private val zone get() = clock.zoneId()
    private val today: Long get() = clock.today().toEpochDay()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L) // 2025-10-09 14:13 CST
        merchants = MerchantRepository(database, clock)
        groupBuys = GroupBuyRepository(database, clock)
        repository = CaptureLeadRepository(database, clock, groupBuys)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun createMerchant(name: String): MerchantProfile = merchants.createMerchant(
        MerchantDraft(
            name = name,
            supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
            stance = MerchantStance.TO_EXPLORE,
            channels = listOf(
                ChannelEntryDraft(
                    platform = ChannelPlatform.MINI_PROGRAM,
                    label = "群接龙",
                    rawTarget = "campus-eats://group/$name",
                    isPreferred = true,
                )
            ),
        )
    )

    @Test
    fun createLead_mergesSameMerchantSameDayIntoSingleLead() = runTest {
        val merchant = createMerchant("甜品商家A")
        val first = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "双拼 13.8 元 18:00 取餐",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 18 * 60)),
        )
        val second = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "17:00 截单，别错过",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, cutoffMinuteOfDay = 17 * 60)),
        )

        val leads = repository.observePendingLeads().first()
        assertThat(leads).hasSize(1)
        assertThat(second.id).isEqualTo(first.id)
        val merged = leads.single()
        assertThat(merged.rawText).contains("双拼 13.8 元")
        assertThat(merged.rawText).contains("17:00 截单")
        // 同一天互补时刻合并成同一场次。
        assertThat(merged.slots).hasSize(1)
        assertThat(merged.slots.single().cutoffMinuteOfDay).isEqualTo(17 * 60)
        assertThat(merged.slots.single().pickupMinuteOfDay).isEqualTo(18 * 60)
    }

    @Test
    fun createLead_repeatedFoldedBundle_doesNotGrowRawText() = runTest {
        val merchant = createMerchant("甜品商家A")
        val first = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "双拼 13.8 元 18:00 取餐\n李四: 明天还有团吗",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 18 * 60)),
        )
        val before = first.rawText!!.length

        // 折叠通知整段带回历史消息：已记录的指纹行重复直接丢弃，rawText 长度不变。
        val repeated = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "双拼 13.8 元 18:00 取餐\n李四: 明天还有团吗\n双拼 13.8 元 18:00 取餐",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 18 * 60)),
        )

        assertThat(repeated.id).isEqualTo(first.id)
        assertThat(repeated.rawText!!.length).isEqualTo(before)
        assertThat(repeated.rawText!!.lineSequence().count { it.contains("双拼 13.8 元") }).isEqualTo(1)
    }

    @Test
    fun createLead_newComplementaryLine_appendsWithoutRepeatingExisting() = runTest {
        val merchant = createMerchant("甜品商家A")
        val first = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "双拼 13.8 元 18:00 取餐",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 18 * 60)),
        )

        val merged = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "17:00 截单，别错过",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, cutoffMinuteOfDay = 17 * 60)),
        )

        assertThat(merged.id).isEqualTo(first.id)
        assertThat(merged.rawText).contains("双拼 13.8 元")
        assertThat(merged.rawText).contains("17:00 截单")
    }

    @Test
    fun createLead_persistsHitKeywordOriginAndCategory() = runTest {
        val lead = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "今晚参团，接龙走起",
            hitKeyword = "接龙",
            hitOrigin = "GROUP",
            hitCategory = "OPEN",
        )

        val stored = repository.getLead(lead.id)
        assertThat(stored?.hitKeyword).isEqualTo("接龙")
        assertThat(stored?.hitOrigin).isEqualTo("GROUP")
        assertThat(stored?.hitCategory).isEqualTo("OPEN")
        assertThat(stored?.hitExplanation).isEqualTo("命中「接龙」· 本群")

        val globalLead = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "明天开团",
            hitKeyword = "开团",
            hitOrigin = "GLOBAL",
            hitCategory = "OPEN",
        )
        assertThat(repository.getLead(globalLead.id)?.hitExplanation).isEqualTo("命中「开团」· 全局")
    }

    @Test
    fun createLead_mergingSlotsKeepsMealSlotAndRawSourceFragment() = runTest {
        val first = repository.createLead(
            source = CaptureLeadSource.MANUAL,
            candidateMerchantName = "甜品商家B",
            slots = listOf(
                LeadSlot(
                    dateEpochDay = today,
                    pickupMinuteOfDay = 18 * 60,
                    mealSlot = CampusMealSlot.LUNCH,
                    rawText = "11:10-11:50 取餐",
                ),
            ),
        )
        val merged = repository.createLead(
            source = CaptureLeadSource.MANUAL,
            candidateMerchantName = "甜品商家B",
            slots = listOf(
                LeadSlot(dateEpochDay = today, cutoffMinuteOfDay = 17 * 60),
            ),
        )

        assertThat(merged.id).isEqualTo(first.id)
        val slot = repository.observePendingLeads().first().single().slots.single()
        assertThat(slot.mealSlot).isEqualTo(CampusMealSlot.LUNCH)
        assertThat(slot.rawText).isEqualTo("11:10-11:50 取餐")
    }

    @Test
    fun createLead_keepsSeparateLeadsForDifferentDays() = runTest {
        val merchant = createMerchant("甜品商家A")
        val first = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 18 * 60)),
        )
        val second = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today + 1, pickupMinuteOfDay = 18 * 60)),
        )

        assertThat(second.id).isNotEqualTo(first.id)
        assertThat(repository.observePendingLeads().first()).hasSize(2)
    }

    @Test
    fun createLead_keepsTwoSlotsWhenSameDayHasDifferentTimes() = runTest {
        val first = repository.createLead(
            source = CaptureLeadSource.MANUAL,
            candidateMerchantName = "甜品商家B",
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 11 * 60)),
        )
        val merged = repository.createLead(
            source = CaptureLeadSource.MANUAL,
            candidateMerchantName = "甜品商家B",
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 18 * 60)),
        )

        assertThat(merged.id).isEqualTo(first.id)
        assertThat(repository.observePendingLeads().first().single().slots)
            .containsExactly(
                LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 11 * 60),
                LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 18 * 60),
            )
    }

    @Test
    fun createLead_mergesPartialNameMatchCaseInsensitively() = runTest {
        val first = repository.createLead(
            source = CaptureLeadSource.MANUAL,
            candidateMerchantName = " 小 甜 家 ",
        )
        val second = repository.createLead(
            source = CaptureLeadSource.MANUAL,
            candidateMerchantName = "小甜家",
        )

        assertThat(second.id).isEqualTo(first.id)
        assertThat(repository.observePendingLeads().first()).hasSize(1)
    }

    @Test
    fun createLead_landsInPendingInboxAndDiscardTakesItOut() = runTest {
        val first = repository.createLead(
            source = CaptureLeadSource.SHARE_TEXT,
            rawText = "  甜品商家A 双拼 13.8 元  \n今晚 18:00 前截单",
            candidateMerchantName = "甜品商家A",
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 18 * 60)),
        )
        val second = repository.createLead(source = CaptureLeadSource.MANUAL, rawText = "群里有新团")

        assertThat(first.rawText).startsWith("甜品商家A 双拼")
        assertThat(first.status).isEqualTo(CaptureLeadStatus.PENDING)
        assertThat(first.isPending).isTrue()
        assertThat(repository.observePendingLeads().first().map { it.id })
            .containsExactly(first.id, second.id)

        repository.discard(first.id)

        assertThat(repository.observePendingLeads().first().map { it.id }).containsExactly(second.id)
        assertThat(repository.getLead(first.id)?.status).isEqualTo(CaptureLeadStatus.DISCARDED)
        assertThat(repository.observeAllLeads().first()).hasSize(2)
    }

    @Test
    fun convertSingle_usesBoundMerchantAndFirstSlotWithoutTouchingOtherSlots() = runTest {
        val merchant = createMerchant("甜品商家A")
        val lead = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "双拼 13.8 元\n12:00 开团，18:00 取餐",
            merchantId = merchant.merchant.id,
            slots = listOf(
                LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 18 * 60),
                LeadSlot(dateEpochDay = today + 1, pickupMinuteOfDay = 12 * 60),
            ),
        )

        val created = repository.convertSingle(lead.id)

        assertThat(created.merchantId).isEqualTo(merchant.merchant.id)
        assertThat(created.disposition).isEqualTo(GroupBuyDisposition.PENDING)
        assertThat(created.summary).isEqualTo("双拼 13.8 元")
        // 只给取餐时刻 → 截单按提前 30 分钟推算。
        assertThat(created.pickupAtEpochMillis)
            .isEqualTo(Instant.parse("2025-10-09T10:00:00Z").toEpochMilli())
        assertThat(created.cutoffAtEpochMillis)
            .isEqualTo(Instant.parse("2025-10-09T09:30:00Z").toEpochMilli())
        assertThat(created.cutoffIsEstimated).isTrue()
        assertThat(groupBuys.observeActivities().first()).hasSize(1)
        assertThat(repository.getLead(lead.id)?.status).isEqualTo(CaptureLeadStatus.CONVERTED)
    }

    @Test
    fun convertedBoundLead_leavesPendingInboxAndCreatesFormalActivity() = runTest {
        // AC6：由线索发起的绑定提交后，线索立即转为正式开团活动，并从捕获线索收件箱消失。
        val merchant = createMerchant("甜品商家A")
        val lead = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "双拼 13.8 元\n12:00 开团，18:00 取餐",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 18 * 60)),
        )
        assertThat(repository.observePendingLeads().first().map { it.id }).containsExactly(lead.id)

        val created = repository.convertSingle(lead.id)

        val pending = repository.observePendingLeads().first()
        assertThat(pending).isEmpty()
        assertThat(groupBuys.observeActivities().first().map { it.id }).containsExactly(created.id)
        assertThat(created.merchantId).isEqualTo(merchant.merchant.id)
        assertThat(repository.getLead(lead.id)?.status).isEqualTo(CaptureLeadStatus.CONVERTED)
    }

    @Test
    fun convertSingle_withoutAnySlotStillCreatesTodayActivity() = runTest {
        val merchant = createMerchant("甜品商家A")
        val lead = repository.createLead(
            source = CaptureLeadSource.SCREENSHOT_OCR,
            rawText = "明天下午群里开团",
            merchantId = merchant.merchant.id,
        )

        val created = repository.convertSingle(lead.id)

        assertThat(created.openAtEpochMillis).isNull()
        assertThat(created.cutoffAtEpochMillis).isNull()
        assertThat(created.summary).isEqualTo("明天下午群里开团")
    }

    @Test
    fun convertSingle_requiresMerchantBeforeCreatingActivity() = runTest {
        val lead = repository.createLead(
            source = CaptureLeadSource.SHARE_TEXT,
            rawText = "甜品商家A 双拼 13.8 元",
            candidateMerchantName = "甜品商家A",
        )

        val error = assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking { repository.convertSingle(lead.id) }
        }
        assertThat(error.message).isEqualTo("请先为这条线索指定商家")
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(repository.getLead(lead.id)?.status).isEqualTo(CaptureLeadStatus.PENDING)
    }

    @Test
    fun convertSingle_rejectsUnsupportedSupplyModeAtEntryWithoutWritingActivity() = runTest {
        // 入口层判形态：零售品牌不开团，转化被入口拒；仓库本身仍宽松（不在这里拒）。
        val retail = merchants.createMerchant(
            MerchantDraft(
                name = "坚果铺",
                supplyMode = SupplyMode.RETAIL_BRAND,
                stance = MerchantStance.TO_EXPLORE,
                channels = emptyList(),
            ),
        )
        val lead = repository.createLead(
            source = CaptureLeadSource.SHARE_TEXT,
            rawText = "坚果铺 每日坚果 39.9 元",
            merchantId = retail.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today)),
        )

        val error = assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { repository.convertSingle(lead.id) }
        }
        assertThat(error.message).contains("零售品牌")
        assertThat(error.message).contains("不支持开团活动")
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(repository.getLead(lead.id)?.status).isEqualTo(CaptureLeadStatus.PENDING)
    }

    @Test
    fun convert_onlyBuildsCheckedSlotsAndHonorsExplicitCutoff() = runTest {
        val merchant = createMerchant("甜品商家A")
        val lead = repository.createLead(
            source = CaptureLeadSource.SHARE_TEXT,
            rawText = "周二两场团",
            slots = listOf(
                LeadSlot(
                    dateEpochDay = today,
                    openMinuteOfDay = 11 * 60,
                    cutoffMinuteOfDay = 11 * 60 + 40,
                    pickupMinuteOfDay = 12 * 60,
                ),
                LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 18 * 60),
                LeadSlot(dateEpochDay = today + 1, pickupMinuteOfDay = 12 * 60),
            ),
        )

        val selections = LeadSlotSelection.defaultsOf(lead.slots)
        assertThat(selections.map { it.createActivity }).containsExactly(true, false, false).inOrder()

        val created = repository.convert(
            leadId = lead.id,
            merchantId = merchant.merchant.id,
            selections = listOf(
                selections[0],
                selections[2].copy(createActivity = true),
            ),
            summaryOverride = "  两场团  ",
        )

        assertThat(created).hasSize(2)
        assertThat(created.map { it.summary }).containsExactly("两场团", "两场团")
        assertThat(created[0].cutoffIsEstimated).isFalse()
        assertThat(created[0].cutoffAtEpochMillis)
            .isEqualTo(Instant.parse("2025-10-09T03:40:00Z").toEpochMilli())
        assertThat(created[1].pickupAtEpochMillis)
            .isEqualTo(Instant.parse("2025-10-10T04:00:00Z").toEpochMilli())
        assertThat(created[1].cutoffIsEstimated).isTrue()
        assertThat(repository.observePendingLeads().first()).isEmpty()
    }

    @Test
    fun createLead_boundSameThreadSameBookingKey_mergesIntoSinglePendingLead() = runTest {
        val merchant = createMerchant("二饭团")
        val first = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "二饭团：明天午餐 11:10 取餐 #小程序://群接龙/demoToken",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 11 * 60, mealSlot = CampusMealSlot.LUNCH)),
        )

        val second = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "二饭团：明天午餐 11:10 取餐 #小程序://群接龙/demoToken 追加奶油卷",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 11 * 60, mealSlot = CampusMealSlot.LUNCH)),
        )

        val pending = repository.observePendingLeads().first()
        assertThat(pending).hasSize(1)
        assertThat(second.id).isEqualTo(first.id)
        assertThat(pending.single().slots.single().mealSlot).isEqualTo(CampusMealSlot.LUNCH)
    }

    @Test
    fun createLead_distinctBookingKeySameDaySlot_staysSeparateLeads() = runTest {
        val merchant = createMerchant("二饭团")
        repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "二饭团：明天午餐 11:10 取餐 #小程序://群接龙/tokenA",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 11 * 60, mealSlot = CampusMealSlot.LUNCH)),
        )
        val second = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "二饭团：明天午餐 11:10 取餐 #小程序://群接龙/tokenB",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 11 * 60, mealSlot = CampusMealSlot.LUNCH)),
        )

        val pending = repository.observePendingLeads().first()
        assertThat(pending).hasSize(2)
        assertThat(second.merchantId).isEqualTo(merchant.merchant.id)
    }

    @Test
    fun createLead_differentMealSlotSameDay_staysSeparateLeads() = runTest {
        val merchant = createMerchant("二饭团")
        repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "二饭团：明天午餐 11:10 取餐",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 11 * 60, mealSlot = CampusMealSlot.LUNCH)),
        )
        val second = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "二饭团：明天晚餐 18:10 取餐",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 18 * 60, mealSlot = CampusMealSlot.DINNER)),
        )

        val pending = repository.observePendingLeads().first()
        assertThat(pending).hasSize(2)
        assertThat(second.slots.single().mealSlot).isEqualTo(CampusMealSlot.DINNER)
    }

    @Test
    fun createLead_convertedLead_isNotMergedAgain() = runTest {
        val merchant = createMerchant("甜品商家A")
        val first = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "双拼 13.8 元 18:00 取餐",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 18 * 60)),
        )
        repository.convertSingle(first.id)
        assertThat(repository.getLead(first.id)?.status).isEqualTo(CaptureLeadStatus.CONVERTED)

        val second = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "17:00 截单，别错过",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, cutoffMinuteOfDay = 17 * 60)),
        )

        // 已处置线索不参与再次归并：新线索独立落库，原 CONVERTED 线索保持不变。
        assertThat(second.id).isNotEqualTo(first.id)
        val pending = repository.observePendingLeads().first()
        assertThat(pending).hasSize(1)
        assertThat(pending.single().id).isEqualTo(second.id)
        assertThat(repository.getLead(first.id)?.status).isEqualTo(CaptureLeadStatus.CONVERTED)
    }

    @Test
    fun createLead_differentMerchantSameCandidateName_staysSeparateLeads() = runTest {
        val merchantA = createMerchant("甜品商家A")
        val merchantB = createMerchant("甜品商家B")
        repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "双拼 13.8 元 18:00 取餐",
            merchantId = merchantA.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 18 * 60)),
        )
        val second = repository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "双拼 13.8 元 18:00 取餐",
            merchantId = merchantB.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 18 * 60)),
        )

        val pending = repository.observePendingLeads().first()
        assertThat(pending).hasSize(2)
        assertThat(second.merchantId).isEqualTo(merchantB.merchant.id)
    }

    @Test
    fun convert_requiresAtLeastOneCheckedSlot() = runTest {
        val merchant = createMerchant("甜品商家A")
        val lead = repository.createLead(
            source = CaptureLeadSource.SHARE_TEXT,
            rawText = "群接龙",
            slots = listOf(LeadSlot(dateEpochDay = today, pickupMinuteOfDay = 12 * 60)),
        )

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                repository.convert(
                    leadId = lead.id,
                    merchantId = merchant.merchant.id,
                    selections = listOf(LeadSlotSelection(lead.slots.first(), createActivity = false)),
                )
            }
        }
        assertThat(repository.getLead(lead.id)?.status).isEqualTo(CaptureLeadStatus.PENDING)
    }
}
