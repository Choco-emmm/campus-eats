package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantSuspectedRuleRepository
import com.campuseats.storage.PickupPointRepository
import com.campuseats.storage.SuspectedRuleCategory
import com.campuseats.storage.SuspectedRuleCandidate
import com.campuseats.storage.SuspectedRuleStatus
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantOperatingProfileServiceTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var points: PickupPointRepository
    private lateinit var suspected: MerchantSuspectedRuleRepository
    private lateinit var service: MerchantOperatingProfileService

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        watchSources = WatchSourceRepository(database, clock)
        points = PickupPointRepository(database, clock)
        suspected = MerchantSuspectedRuleRepository(database, clock)
        service = MerchantOperatingProfileService(
            merchants = merchants,
            watchSources = watchSources,
            suspectedRules = suspected,
            pickupPoints = points,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun seedMerchant(ruleNote: String? = null, rules: List<BookingWindowRule> = emptyList()) =
        merchants.createQuickMerchant("家常小馆", SupplyMode.DELIVERY).merchant.id.also { merchantId ->
            if (ruleNote != null || rules.isNotEmpty()) {
                val existing = requireNotNull(merchants.getMerchant(merchantId))
                merchants.updateMerchant(
                    MerchantDraft(
                        id = merchantId,
                        name = existing.merchant.name,
                        supplyMode = existing.merchant.supplyMode,
                        stance = existing.merchant.stance,
                        ruleNote = ruleNote,
                        bookingWindowRules = rules,
                        channels = existing.channels.map { entry ->
                            ChannelEntryDraft(
                                id = entry.id,
                                platform = entry.platform,
                                label = entry.label,
                                rawTarget = entry.rawTarget,
                                isPreferred = entry.isPreferred,
                            )
                        },
                    ),
                )
            }
        }

    @Test
    fun promoteRule_appendsNonPickupRuleToRuleNoteAndRemovesSuspectedRow() = runTest {
        val merchantId = seedMerchant()
        val seeded = suspected.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, "每天傍晚 6 点开团")),
        )

        service.promoteRule(merchantId, seeded.single().id)

        val updated = requireNotNull(merchants.getMerchant(merchantId))
        assertThat(updated.merchant.ruleNote).isEqualTo("每天傍晚 6 点开团")
        assertThat(suspected.listActive(merchantId)).isEmpty()
    }

    @Test
    fun promoteRule_matchedPickupPoint_preservesSourceInheritanceAndCampusOverride() = runTest {
        val merchantId = seedMerchant()
        val point = points.addFavoritePoint("三饭天台", listOf("三饭"))
        val inherited = watchSources.save(merchantId, "三饭福利群", WatchSourceType.GROUP_CHAT)
        val other = points.addFavoritePoint("南门", emptyList())
        val overridden = watchSources.save(
            merchantId, "另一校区", WatchSourceType.GROUP_CHAT, pickupPointIds = listOf(other.id),
        )
        val seeded = suspected.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.PICKUP_POINT, "三饭")),
        )

        service.promoteRule(merchantId, seeded.single().id)

        assertThat(watchSources.listOwnPointIds(inherited.id)).isEmpty()
        assertThat(watchSources.listSupportedPointIds(inherited.id)).containsExactly(point.id)
        assertThat(watchSources.listSupportedPointIds(overridden.id)).containsExactly(other.id)
        val updated = requireNotNull(merchants.getMerchant(merchantId))
        assertThat(updated.merchant.ruleNote).isNull()
        assertThat(suspected.listActive(merchantId)).isEmpty()
    }

    @Test
    fun clearActiveRules_deletesOnlyActiveRulesAndKeepsIgnored() = runTest {
        val merchantId = seedMerchant()
        val seeded = suspected.mergeCandidates(
            merchantId,
            listOf(
                SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, "傍晚 6 点开团"),
                SuspectedRuleCandidate(SuspectedRuleCategory.WEEKDAY, "周三不出摊"),
            ),
        )
        service.ignoreRule(merchantId, seeded.first().id)

        service.clearActiveRules(merchantId)

        assertThat(suspected.listActive(merchantId)).isEmpty()
        assertThat(requireNotNull(suspected.get(merchantId, seeded.first().id)).status)
            .isEqualTo(SuspectedRuleStatus.IGNORED)
    }

    @Test
    fun ignoreRule_marksIgnoredAndMergeSeamDoesNotRevive() = runTest {
        val merchantId = seedMerchant()
        val seeded = suspected.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.COMMAND_NOISE, "口令含「今天的团」")),
        )

        service.ignoreRule(merchantId, seeded.single().id)
        val merged = service.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.COMMAND_NOISE, "口令含「今天的团」")),
        )

        assertThat(merged).isEmpty()
        assertThat(requireNotNull(suspected.get(merchantId, seeded.single().id)).status)
            .isEqualTo(SuspectedRuleStatus.IGNORED)
    }

    @Test
    fun buildContextText_lockedRulesFirstWithPriorityNoteThenActiveSuspected() = runTest {
        val rule = BookingWindowRule(
            id = "rule-1",
            slot = CampusMealSlot.LUNCH,
            repeat = BookingRepeat.DAILY,
            openMinuteOfDay = 11 * 60,
            cutoffMinuteOfDay = 12 * 60 + 30,
        )
        val merchantId = seedMerchant(ruleNote = "每天中午 12 点开团", rules = listOf(rule))
        suspected.mergeCandidates(
            merchantId,
            listOf(
                SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, "傍晚 6 点截单"),
                SuspectedRuleCandidate(SuspectedRuleCategory.WEEKDAY, "周三不出摊"),
            ),
        )

        val text = service.buildContextText(merchantId)

        val lockedIndex = text.indexOf("【锁定规则")
        val aiIndex = text.indexOf("【AI 推测规律")
        assertThat(lockedIndex).isGreaterThan(-1)
        assertThat(aiIndex).isGreaterThan(lockedIndex)
        assertThat(text).contains("最高权威")
        assertThat(text).contains("发团规律说明：每天中午 12 点开团")
        assertThat(text).contains("预订窗口：午餐")
        assertThat(text).contains("开截团节奏：傍晚 6 点截单")
        assertThat(text).contains("出摊星期：周三不出摊")
    }

    @Test
    fun buildContextText_emptySuspectedZoneRendersNoRule() = runTest {
        val merchantId = seedMerchant(ruleNote = "常驻出摊")

        val text = service.buildContextText(merchantId)

        val aiIndex = text.indexOf("【AI 推测规律")
        assertThat(text.substring(aiIndex)).contains("· 无")
    }

    @Test
    fun editAndPromoteRule_lockedSummaryShowsDefaultEvenWhenEveryGroupOverridesIt() = runTest {
        val merchantId = seedMerchant()
        val default = points.addFavoritePoint("三饭")
        val other = points.addFavoritePoint("南门")
        val source = watchSources.save(
            merchantId, "另一校区", WatchSourceType.GROUP_CHAT, pickupPointIds = listOf(other.id),
        )
        val rule = suspected.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.PICKUP_POINT, "旧取餐点")),
        ).single()

        service.editAndPromoteRule(merchantId, rule.id, editedText = "三饭")

        assertThat(watchSources.listSupportedPointIds(source.id)).containsExactly(other.id)
        val profile = service.profile(merchantId)
        assertThat(profile.merchant.defaultPickupPointIds).containsExactly(default.id)
        assertThat(profile.lockedRules).contains(LockedRuleEntry("常用取餐点", "三饭、南门"))
    }

    @Test
    fun promoteRule_pickupPointWithZeroWatchSources_writesMerchantDefaultPoints() = runTest {
        val merchantId = seedMerchant()
        val point = points.addFavoritePoint("三饭天台", listOf("三饭"))
        val seeded = suspected.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.PICKUP_POINT, "三饭")),
        )

        service.promoteRule(merchantId, seeded.single().id)

        val updated = requireNotNull(merchants.getMerchant(merchantId))
        assertThat(updated.merchant.defaultPickupPointIds).containsExactly(point.id)
        assertThat(updated.merchant.ruleNote).isNull()
        assertThat(suspected.listActive(merchantId)).isEmpty()
        assertThat(service.profile(merchantId).lockedRules)
            .contains(LockedRuleEntry("常用取餐点", "三饭天台"))
    }

    @Test
    fun promoteRule_pickupPointWithMixedTokens_locksMatchedDefaultsAndAppendsUnmatchedToRuleNote() = runTest {
        val merchantId = seedMerchant()
        val point = points.addFavoritePoint("三饭")
        val seeded = suspected.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.PICKUP_POINT, "三饭、西门小亭")),
        )

        service.promoteRule(merchantId, seeded.single().id)

        val updated = requireNotNull(merchants.getMerchant(merchantId))
        assertThat(updated.merchant.defaultPickupPointIds).containsExactly(point.id)
        assertThat(updated.merchant.ruleNote).isEqualTo("西门小亭")
        assertThat(suspected.listActive(merchantId)).isEmpty()
    }

    @Test
    fun editAndPromoteRule_pickupPointWithZeroWatchSources_writesDefaultsAndAppendsUnmatchedTokens() = runTest {
        val merchantId = seedMerchant()
        val point = points.addFavoritePoint("南门")
        val rule1 = suspected.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.PICKUP_POINT, "西区外卖柜")),
        ).single()

        service.editAndPromoteRule(
            merchantId = merchantId,
            ruleId = rule1.id,
            editedText = point.name,
            pickupPointId = point.id,
        )

        val afterFirst = requireNotNull(merchants.getMerchant(merchantId))
        assertThat(afterFirst.merchant.defaultPickupPointIds).containsExactly(point.id)
        assertThat(afterFirst.merchant.ruleNote).isNull()
        assertThat(suspected.isIgnored(merchantId, "西区外卖柜")).isTrue()

        val rule2 = suspected.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.PICKUP_POINT, "旧北门点")),
        ).single()
        service.editAndPromoteRule(
            merchantId = merchantId,
            ruleId = rule2.id,
            editedText = "南门、校外小摊",
            pickupPointId = null,
        )

        val afterSecond = requireNotNull(merchants.getMerchant(merchantId))
        assertThat(afterSecond.merchant.defaultPickupPointIds).containsExactly(point.id)
        assertThat(afterSecond.merchant.ruleNote).isEqualTo("校外小摊")
        assertThat(suspected.isIgnored(merchantId, "旧北门点")).isTrue()
    }

    @Test
    fun buildContextText_includesPickupMinuteOfDayAndMerchantDefaultPointsWithZeroSources() = runTest {
        val rule = BookingWindowRule(
            id = "r-pickup",
            slot = CampusMealSlot.LUNCH,
            repeat = BookingRepeat.DAILY,
            openMinuteOfDay = null,
            cutoffMinuteOfDay = null,
            pickupMinuteOfDay = 12 * 60 + 15,
        )
        val merchantId = seedMerchant(rules = listOf(rule))
        val point = points.addFavoritePoint("三饭天台")
        merchants.replaceDefaultPickupPointIds(merchantId, listOf(point.id))

        val text = service.buildContextText(merchantId)

        assertThat(text).contains("预订窗口：午餐（每天）：取餐 12:15")
        assertThat(text).contains("常用取餐点：三饭天台")
    }
}
