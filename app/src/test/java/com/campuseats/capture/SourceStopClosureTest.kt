package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeOcrEngine
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * 来源级停接短语（#193）：群词表 `stop` 类命中接进既有停接管线。
 *
 * - 唯一归场才关场；零个 / 多个候选不关任何场，落停接线索并给待确认理由；
 * - 同一条消息带倒计时时只更新截单时间，不关闭（沿用既有优先级）；
 * - 停接词只在添加它的来源生效，其他来源 / 未绑定来源 / 全局词表判定不变；
 * - 同一群词表的开团词与停接词各自生效、互不吞；
 * - 线索审计沿用 #215 的 `hitKeyword / hitOrigin / hitCategory` 字段。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourceStopClosureTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leadRepository: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var service: GroupBuyCaptureService

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val now: Long get() = clock.nowEpochMillis()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L) // 2025-10-09 周四 14:13 CST
        merchants = MerchantRepository(database, clock)
        groupBuys = GroupBuyRepository(database, clock)
        leadRepository = CaptureLeadRepository(database, clock, groupBuys)
        watchSources = WatchSourceRepository(database, clock)
        service = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leadRepository,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun merchant(
        name: String,
        supplyMode: SupplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
    ): MerchantProfile = merchants.createMerchant(
        MerchantDraft(
            name = name,
            supplyMode = supplyMode,
            stance = MerchantStance.TO_EXPLORE,
            channels = listOf(
                ChannelEntryDraft(
                    platform = ChannelPlatform.WECHAT_GROUP,
                    label = "群接龙",
                    rawTarget = "campus-eats://group/$name",
                    isPreferred = true,
                )
            ),
        )
    )

    private fun millisOn(date: LocalDate, minuteOfDay: Int): Long =
        date.atTime(minuteOfDay / 60, minuteOfDay % 60)
            .atZone(zone).toInstant().toEpochMilli()

    private suspend fun seedActivity(
        merchantId: String,
        date: LocalDate,
        slot: CampusMealSlot,
        openMinuteOfDay: Int,
        cutoffMinuteOfDay: Int,
        pickupMinuteOfDay: Int?,
        summary: String,
    ) = groupBuys.upsertAutoCaptured(
        GroupBuyActivityDraft(
            merchantId = merchantId,
            openAtEpochMillis = millisOn(date, openMinuteOfDay),
            cutoffAtEpochMillis = millisOn(date, cutoffMinuteOfDay),
            pickupAtEpochMillis = pickupMinuteOfDay?.let { millisOn(date, it) },
            summary = summary,
            mealDateEpochDay = date.toEpochDay(),
            mealSlot = slot,
        )
    )!!

    // AC3：命中来源停接短语且场次唯一 → 只关闭该场，其他场次状态不变；审计记命中词 / 本群 / 停接。
    @Test
    fun groupStopPhrase_uniqueSession_closesOnlyThatActivity_othersKeptOpen() = runTest {
        val target = merchant("波波团餐")
        watchSources.save(
            merchantId = target.merchant.id,
            sourceName = "波波福利群",
            sourceType = WatchSourceType.GROUP_CHAT,
            keywordList = StoredKeywordList(stop = listOf("暂停接单")),
        )
        val lunch = seedActivity(
            target.merchant.id, LocalDate.of(2025, 10, 9), CampusMealSlot.LUNCH,
            11 * 60, 11 * 60 + 30, 12 * 60 + 10, "10.09 午餐",
        )
        val dinner = seedActivity(
            target.merchant.id, LocalDate.of(2025, 10, 9), CampusMealSlot.DINNER,
            17 * 60 + 30, 19 * 60, null, "10.09 晚餐",
        )

        val outcome = service.ingestNotification(
            groupKey = "波波福利群",
            messageId = "m1",
            text = "波波团餐：今天午餐暂停接单",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        val closed = groupBuys.getActivity(lunch.id)!!
        assertThat(closed.isClosed).isTrue()
        val keptDinner = groupBuys.getActivity(dinner.id)!!
        assertThat(keptDinner.isClosed).isFalse()

        val closedOutcome = outcome as GroupBuyCaptureOutcome.ClosedExisting
        assertThat(closedOutcome.activities).hasSize(1)
        assertThat(closedOutcome.activities.first().id).isEqualTo(lunch.id)
    }

    // AC4（零个）：作用域内无可关闭活动 → 不关场，落停接线索并记「未定位到未结束活动」。
    @Test
    fun groupStopPhrase_noMatchingActivity_landsStopLeadWithoutClosing() = runTest {
        val target = merchant("波波团餐")
        watchSources.save(
            merchantId = target.merchant.id,
            sourceName = "波波福利群",
            sourceType = WatchSourceType.GROUP_CHAT,
            keywordList = StoredKeywordList(stop = listOf("暂停接单")),
        )
        // 既有场次落在另一用餐日，不在本次停接作用域内。
        seedActivity(
            target.merchant.id, LocalDate.of(2025, 10, 11), CampusMealSlot.LUNCH,
            11 * 60, 11 * 60 + 30, 12 * 60 + 10, "10.11 午餐",
        )

        val outcome = service.ingestNotification(
            groupKey = "波波福利群",
            messageId = "m1",
            text = "波波团餐：今天午餐暂停接单",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        val stopLead = outcome as GroupBuyCaptureOutcome.LeadCreated
        assertThat(stopLead.reasonCode).isEqualTo(StopClosureLocatability.NO_MATCHING_ACTIVITY)
        groupBuys.observeActivities().first().forEach { assertThat(it.isClosed).isFalse() }

        // AC8：线索审计仍记 #215 的命中词 / 来源 / 类别字段，不另加字段。
        assertThat(stopLead.lead.hitKeyword).isEqualTo("暂停接单")
        assertThat(stopLead.lead.hitOrigin).isEqualTo("GROUP")
        assertThat(stopLead.lead.hitCategory).isEqualTo("STOP")
    }

    // AC4（多个）：同作用域多场并存 → 不关场，落停接线索并记「同作用域存在多场活动」。
    @Test
    fun groupStopPhrase_multipleSessions_landsStopLeadWithoutClosing() = runTest {
        val target = merchant("波波团餐")
        watchSources.save(
            merchantId = target.merchant.id,
            sourceName = "波波福利群",
            sourceType = WatchSourceType.GROUP_CHAT,
            keywordList = StoredKeywordList(stop = listOf("暂停接单")),
        )
        val lunch = seedActivity(
            target.merchant.id, LocalDate.of(2025, 10, 9), CampusMealSlot.LUNCH,
            11 * 60, 11 * 60 + 30, 12 * 60 + 10, "10.09 午餐",
        )
        val dinner = seedActivity(
            target.merchant.id, LocalDate.of(2025, 10, 9), CampusMealSlot.DINNER,
            17 * 60 + 30, 19 * 60, null, "10.09 晚餐",
        )

        val outcome = service.ingestNotification(
            groupKey = "波波福利群",
            messageId = "m1",
            text = "波波团餐：现在暂停接单",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        val stopLead = outcome as GroupBuyCaptureOutcome.LeadCreated
        assertThat(stopLead.reasonCode).isEqualTo(StopClosureLocatability.MULTIPLE_MATCHING_ACTIVITIES)
        assertThat(groupBuys.getActivity(lunch.id)!!.isClosed).isFalse()
        assertThat(groupBuys.getActivity(dinner.id)!!.isClosed).isFalse()
        assertThat(stopLead.lead.hitKeyword).isEqualTo("暂停接单")
        assertThat(stopLead.lead.hitOrigin).isEqualTo("GROUP")
        assertThat(stopLead.lead.hitCategory).isEqualTo("STOP")
    }

    // AC5：停接消息同时带倒计时 → 只更新该场截单时间，不关闭（倒计时优先于停接，沿用既有优先级）。
    @Test
    fun groupStopPhrase_withCountdown_updatesCutoffWithoutClosing() = runTest {
        val target = merchant("波波团餐")
        watchSources.save(
            merchantId = target.merchant.id,
            sourceName = "波波福利群",
            sourceType = WatchSourceType.GROUP_CHAT,
            // 群词表沿用内置停接词；正文同时命中倒计时与停接词时倒计时优先。
            keywordList = StoredKeywordList(stop = listOf("截单")),
        )
        val lunch = seedActivity(
            target.merchant.id, LocalDate.of(2025, 10, 9), CampusMealSlot.LUNCH,
            11 * 60, 11 * 60 + 30, 12 * 60 + 10, "10.09 午餐",
        )

        val outcome = service.ingestNotification(
            groupKey = "波波福利群",
            messageId = "m1",
            text = "波波团餐：还有 10 分钟截单",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.CutoffUpdated::class.java)
        val updated = groupBuys.getActivity(lunch.id)!!
        assertThat(updated.isClosed).isFalse()
        assertThat(updated.isAccepting).isTrue()
        assertThat(updated.cutoffAtEpochMillis).isGreaterThan(now)
    }

    // AC2：停接短语只在添加它的来源生效；其他已绑定来源、未绑定来源均不因它改变判定。
    @Test
    fun groupStopPhrase_doesNotLeakToOtherOrUnboundSources() = runTest {
        val sourceA = merchant("波波团餐A")
        watchSources.save(
            merchantId = sourceA.merchant.id,
            sourceName = "波波A群",
            sourceType = WatchSourceType.GROUP_CHAT,
            // 专属短语不命中任何内置开 / 停 / 屏蔽词，便于验证来源隔离。
            keywordList = StoredKeywordList(stop = listOf("本轮停售")),
        )
        val sourceB = merchant("波波团餐B")
        watchSources.save(
            merchantId = sourceB.merchant.id,
            sourceName = "波波B群",
            sourceType = WatchSourceType.GROUP_CHAT,
            // 群词表为空：回退全局词表，不含来源 A 的专属停接短语。
        )
        val lunchA = seedActivity(
            sourceA.merchant.id, LocalDate.of(2025, 10, 9), CampusMealSlot.LUNCH,
            11 * 60, 11 * 60 + 30, 12 * 60 + 10, "10.09 午餐",
        )

        // 其他已绑定来源：专属停接短语不在其生效词表内，不走停接分支。
        val fromB = service.ingestNotification(
            groupKey = "波波B群",
            messageId = "m-b",
            text = "波波团餐B：本轮停售",
            epochMillis = now,
        )
        assertThat(fromB).isNotInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        (fromB as? GroupBuyCaptureOutcome.LeadCreated)?.let { lead ->
            assertThat(lead.reasonCode).isNull()
            assertThat(lead.lead.hitCategory).isNotEqualTo("STOP")
        }

        // 未绑定来源：只走全局词表，同样不被来源专属停接短语触发。
        val fromUnbound = service.ingestNotification(
            groupKey = "随便一个宿舍群",
            messageId = "m-u",
            text = "波波团餐A：本轮停售",
            epochMillis = now,
        )
        assertThat(fromUnbound).isNotInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        (fromUnbound as? GroupBuyCaptureOutcome.LeadCreated)?.let { lead ->
            assertThat(lead.reasonCode).isNull()
            assertThat(lead.lead.hitCategory).isNotEqualTo("STOP")
        }

        // 来源 A 自己的既有场次仍保持原样，未被上面两条消息关闭。
        assertThat(groupBuys.getActivity(lunchA.id)!!.isClosed).isFalse()
    }

    // AC6：同一群词表同时含开团词与停接词，两类词各自生效、互不吞。
    @Test
    fun groupOpenAndStopWords_coexist_bothCategoriesEffective() = runTest {
        val target = merchant("波波团餐")
        watchSources.save(
            merchantId = target.merchant.id,
            sourceName = "波波福利群",
            sourceType = WatchSourceType.GROUP_CHAT,
            keywordList = StoredKeywordList(
                open = listOf("补单"),
                stop = listOf("暂停接单"),
            ),
        )

        // 开团词命中 → 走进场判定，自动成场。
        val openOutcome = service.ingestNotification(
            groupKey = "波波福利群",
            messageId = "m-open",
            text = "波波团餐：今天午餐 11:10 取餐 补单",
            epochMillis = now,
        )
        assertThat(openOutcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val opened = groupBuys.observeActivities().first().single()
        assertThat(opened.mealSlot).isEqualTo(CampusMealSlot.LUNCH)

        // 停接词命中 → 走停接判定，关闭唯一场次；开团词不吞停接、停接词也不吞开团。
        val stopOutcome = service.ingestNotification(
            groupKey = "波波福利群",
            messageId = "m-stop",
            text = "波波团餐：今天午餐暂停接单",
            epochMillis = now,
        )
        assertThat(stopOutcome).isInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        assertThat(groupBuys.getActivity(opened.id)!!.isClosed).isTrue()
    }

    // AC7：群词表为空（回退全局）时行为与升级前一致；旧数据按「无来源专用停接词」处理。
    @Test
    fun emptyGroupList_fallsBackToGlobalStopWords() = runTest {
        val target = merchant("波波团餐")
        watchSources.save(
            merchantId = target.merchant.id,
            sourceName = "波波福利群",
            sourceType = WatchSourceType.GROUP_CHAT,
            // 不显式传入群词表：等价于旧数据 / 空表，回退全局种子停接词。
        )
        val lunch = seedActivity(
            target.merchant.id, LocalDate.of(2025, 10, 9), CampusMealSlot.LUNCH,
            11 * 60, 11 * 60 + 30, 12 * 60 + 10, "10.09 午餐",
        )

        val outcome = service.ingestNotification(
            groupKey = "波波福利群",
            messageId = "m1",
            text = "波波团餐：今天午餐已停接",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        assertThat(groupBuys.getActivity(lunch.id)!!.isClosed).isTrue()
    }
}
