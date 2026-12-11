package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.WatchSourceEntity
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
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var repository: MerchantRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        repository = MerchantRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun createMerchant_persistsProfileWithUuidAliasesAndMultipleChannels() = runTest {
        val created = repository.createMerchant(
            MerchantDraft(
                name = "甜品商家A",
                aliases = listOf(" 甜品A ", "商家A群", "甜品A", " "),
                supplyMode = SupplyMode.DELIVERY,
                stance = MerchantStance.FAVORITE,
                noteUrl = "https://example.com/notes/merchant-a",
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MEITUAN,
                        label = "美团店",
                        rawTarget = "https://dpurl.cn/demo-a",
                        isPreferred = false,
                    ),
                    ChannelEntryDraft(
                        platform = ChannelPlatform.TAOBAO_SHANGOU,
                        label = "闪购店",
                        rawTarget = "￥DEMO_CODE_A￥",
                        isPreferred = true,
                    ),
                ),
            )
        )

        assertThat(UUID.fromString(created.merchant.id)).isNotNull()
        assertThat(created.merchant.name).isEqualTo("甜品商家A")
        assertThat(created.merchant.aliases).containsExactly("甜品A", "商家A群").inOrder()
        assertThat(created.merchant.supplyMode).isEqualTo(SupplyMode.DELIVERY)
        assertThat(created.merchant.stance).isEqualTo(MerchantStance.FAVORITE)
        assertThat(created.merchant.noteUrl).isEqualTo("https://example.com/notes/merchant-a")
        assertThat(created.merchant.createdAtEpochMillis).isEqualTo(1_760_000_000_000L)
        assertThat(created.channels).hasSize(2)
        assertThat(created.preferredChannel?.platform).isEqualTo(ChannelPlatform.TAOBAO_SHANGOU)

        val fetched = repository.observeMerchant(created.merchant.id).first()
        assertThat(fetched).isEqualTo(created)
    }

    @Test
    fun createMerchant_taobaoChannel_perservesWholeShareSegmentVerbatim() = runTest {
        val taobaoSample =
            "67💲ulUK6kUQ4Oi£ https://m.tb.cn/h.jtYJsYz  HU591 我分享给你了一个超赞的内容，快来看看吧"

        val created = repository.createMerchant(
            MerchantDraft(
                name = "甜品商家A",
                supplyMode = SupplyMode.DELIVERY,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.TAOBAO_SHANGOU,
                        label = "淘宝闪购",
                        rawTarget = taobaoSample,
                        isPreferred = true,
                    ),
                ),
            ),
        )

        val fetched = requireNotNull(repository.observeMerchant(created.merchant.id).first())
        val channel = fetched.channels.single()
        assertThat(channel.platform).isEqualTo(ChannelPlatform.TAOBAO_SHANGOU)
        assertThat(channel.rawTarget).isEqualTo(taobaoSample)
        assertThat(channel.rawTarget).contains("💲")
        assertThat(channel.rawTarget).contains("£")
        assertThat(channel.rawTarget).contains("HU591")
        assertThat(channel.rawTarget)
            .contains("我分享给你了一个超赞的内容，快来看看吧")
    }

    @Test
    fun createMerchant_rejectsBlankNameButAllowsZeroChannels() = runTest {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                repository.createMerchant(
                    MerchantDraft(
                        name = "   ",
                        supplyMode = SupplyMode.DELIVERY,
                        channels = listOf(
                            ChannelEntryDraft(
                                platform = ChannelPlatform.MEITUAN,
                                rawTarget = "https://dpurl.cn/demo",
                                isPreferred = true,
                            )
                        ),
                    )
                )
            }
        }

        val created = repository.createMerchant(
            MerchantDraft(
                name = "面包商家B",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = emptyList(),
            )
        )
        assertThat(created.channels).isEmpty()
        val fetched = repository.observeMerchant(created.merchant.id).first()
        assertThat(fetched?.channels).isEmpty()
    }

    @Test
    fun retailBrandMerchant_persistsWithNewEcommerceAndOfflineChannels() = runTest {
        val created = repository.createMerchant(
            MerchantDraft(
                name = "农心",
                aliases = listOf("三养"),
                supplyMode = SupplyMode.RETAIL_BRAND,
                stance = MerchantStance.TO_EXPLORE,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.TAOBAO_TMALL,
                        rawTarget = "https://detail.tmall.com/item.htm?id=1",
                        isPreferred = true,
                    ),
                    ChannelEntryDraft(
                        platform = ChannelPlatform.JD,
                        rawTarget = "https://item.jd.com/10001.html",
                    ),
                    ChannelEntryDraft(
                        platform = ChannelPlatform.PDD,
                        rawTarget = "农心辛拉面五连包",
                    ),
                    ChannelEntryDraft(
                        platform = ChannelPlatform.OFFLINE_MARKET,
                        rawTarget = "学校南门商超",
                    ),
                ),
            )
        )

        assertThat(created.merchant.supplyMode).isEqualTo(SupplyMode.RETAIL_BRAND)
        assertThat(created.channels.map { it.platform })
            .containsExactly(
                ChannelPlatform.TAOBAO_TMALL,
                ChannelPlatform.JD,
                ChannelPlatform.PDD,
                ChannelPlatform.OFFLINE_MARKET,
            ).inOrder()

        val fetched = repository.observeMerchant(created.merchant.id).first()
        assertThat(fetched?.merchant?.supplyMode).isEqualTo(SupplyMode.RETAIL_BRAND)
        assertThat(fetched?.channels?.map { it.platform })
            .containsExactly(
                ChannelPlatform.TAOBAO_TMALL,
                ChannelPlatform.JD,
                ChannelPlatform.PDD,
                ChannelPlatform.OFFLINE_MARKET,
            ).inOrder()

        val other = repository.createMerchant(
            MerchantDraft(
                name = "外卖店",
                supplyMode = SupplyMode.DELIVERY,
                channels = emptyList(),
            )
        )
        val filtered = repository.observeMerchants(
            MerchantFilter(supplyMode = SupplyMode.RETAIL_BRAND),
        ).first()
        assertThat(filtered.map { it.merchant.id }).containsExactly(created.merchant.id)
        assertThat(filtered.none { it.merchant.id == other.merchant.id }).isTrue()
    }

    @Test
    fun updateMerchant_canDropChannelsDownToZero() = runTest {
        val created = repository.createMerchant(
            MerchantDraft(
                name = "轻食店",
                supplyMode = SupplyMode.DELIVERY,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MEITUAN,
                        rawTarget = "https://dpurl.cn/a",
                        isPreferred = true,
                    )
                ),
            )
        )

        val updated = repository.updateMerchant(
            MerchantDraft(
                id = created.merchant.id,
                name = "轻食店",
                supplyMode = SupplyMode.DELIVERY,
                channels = emptyList(),
            )
        )
        assertThat(updated.channels).isEmpty()
        val fetched = repository.observeMerchant(created.merchant.id).first()
        assertThat(fetched?.channels).isEmpty()
    }

    @Test
    fun createMerchant_normalizesExactlyOnePreferredChannel() = runTest {
        val noneMarked = repository.createMerchant(
            MerchantDraft(
                name = "面包商家B",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WEIDIAN,
                        rawTarget = "https://weidian.com/?userid=10001",
                        isPreferred = false,
                    ),
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MINI_PROGRAM,
                        rawTarget = "#小程序://快团团/demoB",
                        isPreferred = false,
                    ),
                ),
            )
        )
        assertThat(noneMarked.channels.count { it.isPreferred }).isEqualTo(1)
        assertThat(noneMarked.preferredChannel?.platform).isEqualTo(ChannelPlatform.WEIDIAN)

        val multipleMarked = repository.createMerchant(
            MerchantDraft(
                name = "团餐商家C",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WECHAT_GROUP,
                        rawTarget = "校园团餐群C",
                        isPreferred = true,
                    ),
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MINI_PROGRAM,
                        rawTarget = "#小程序://群接龙/demoC",
                        isPreferred = true,
                    ),
                ),
            )
        )
        assertThat(multipleMarked.channels.count { it.isPreferred }).isEqualTo(1)
        assertThat(multipleMarked.preferredChannel?.platform).isEqualTo(ChannelPlatform.WECHAT_GROUP)
    }

    @Test
    fun customGroupsAndUpdateMerchant_supportsMultiGroupTaggingAndAtomicUpdates() = runTest {
        val lunchGroup = repository.createGroup("午饭")
        val lightGroup = repository.createGroup("轻食")
        val bakeryGroup = repository.createGroup("面包")

        assertThat(repository.observeGroups().first().map { it.name })
            .containsExactly("午饭", "轻食", "面包").inOrder()

        // Duplicate group name is rejected
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                repository.createGroup(" 午饭 ")
            }
        }

        val created = repository.createMerchant(
            MerchantDraft(
                name = "轻食商家D",
                aliases = listOf("沙拉D"),
                supplyMode = SupplyMode.DELIVERY,
                stance = MerchantStance.TO_EXPLORE,
                groupIds = setOf(lunchGroup.id, lightGroup.id),
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MEITUAN,
                        rawTarget = "https://dpurl.cn/demo-d1",
                        isPreferred = true,
                    )
                ),
            )
        )
        assertThat(created.groups.map { it.name }).containsExactly("午饭", "轻食").inOrder()

        clock.advanceByMillis(5_000L)
        val updated = repository.updateMerchant(
            MerchantDraft(
                id = created.merchant.id,
                name = "轻食商家D（更新）",
                aliases = listOf("沙拉D", "轻食D店"),
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                stance = MerchantStance.FAVORITE,
                noteUrl = "https://example.com/d-menu",
                groupIds = setOf(lightGroup.id, bakeryGroup.id),
                channels = listOf(
                    ChannelEntryDraft(
                        id = created.channels.first().id,
                        platform = ChannelPlatform.MEITUAN,
                        rawTarget = "https://dpurl.cn/demo-d1",
                        isPreferred = false,
                    ),
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WECHAT_GROUP,
                        rawTarget = "校园轻食群D",
                        isPreferred = true,
                    ),
                ),
            )
        )

        assertThat(updated.merchant.id).isEqualTo(created.merchant.id)
        assertThat(updated.merchant.createdAtEpochMillis).isEqualTo(1_760_000_000_000L)
        assertThat(updated.merchant.updatedAtEpochMillis).isEqualTo(1_760_000_005_000L)
        assertThat(updated.merchant.name).isEqualTo("轻食商家D（更新）")
        assertThat(updated.merchant.stance).isEqualTo(MerchantStance.FAVORITE)
        assertThat(updated.groups.map { it.name }).containsExactly("轻食", "面包").inOrder()
        assertThat(updated.channels).hasSize(2)
        assertThat(updated.preferredChannel?.platform).isEqualTo(ChannelPlatform.WECHAT_GROUP)

        // Renaming and deleting a group updates merchant relations cleanly
        repository.renameGroup(lightGroup.id, "低脂轻食")
        repository.deleteGroup(bakeryGroup.id)
        val afterGroupEdit = repository.observeMerchant(created.merchant.id).first()!!
        assertThat(afterGroupEdit.groups.map { it.name }).containsExactly("低脂轻食")

        // Quick stance update preserves everything else
        clock.advanceByMillis(2_000L)
        repository.updateStance(created.merchant.id, MerchantStance.AVOID)
        val afterStance = repository.observeMerchant(created.merchant.id).first()!!
        assertThat(afterStance.merchant.stance).isEqualTo(MerchantStance.AVOID)
        assertThat(afterStance.merchant.updatedAtEpochMillis).isEqualTo(1_760_000_007_000L)
    }

    @Test
    fun filteringArchivingAndSoftDeleteRestore_behaveDeterministically() = runTest {
        val lunch = repository.createGroup("午饭")
        val bakery = repository.createGroup("面包")

        val m1 = repository.createMerchant(
            MerchantDraft(
                name = "面馆商家E",
                aliases = listOf("拉面E"),
                supplyMode = SupplyMode.DELIVERY,
                stance = MerchantStance.FAVORITE,
                groupIds = setOf(lunch.id),
                channels = listOf(ChannelEntryDraft(platform = ChannelPlatform.MEITUAN, rawTarget = "https://dpurl.cn/e", isPreferred = true)),
            )
        )
        val m2 = repository.createMerchant(
            MerchantDraft(
                name = "烘焙商家F",
                aliases = listOf("欧包F"),
                supplyMode = SupplyMode.ONLINE_BAKERY,
                stance = MerchantStance.TO_EXPLORE,
                groupIds = setOf(bakery.id),
                channels = listOf(ChannelEntryDraft(platform = ChannelPlatform.WEIDIAN, rawTarget = "https://weidian.com/?userid=2", isPreferred = true)),
            )
        )
        val m3 = repository.createMerchant(
            MerchantDraft(
                name = "踩雷商家G",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                stance = MerchantStance.AVOID,
                groupIds = setOf(lunch.id),
                channels = listOf(ChannelEntryDraft(platform = ChannelPlatform.WECHAT_GROUP, rawTarget = "团餐群G", isPreferred = true)),
            )
        )

        // Filter by supplyMode, stance, group, and alias query
        assertThat(repository.observeMerchants(MerchantFilter(supplyMode = SupplyMode.ONLINE_BAKERY)).first().map { it.merchant.id })
            .containsExactly(m2.merchant.id)
        assertThat(repository.observeMerchants(MerchantFilter(stance = MerchantStance.AVOID)).first().map { it.merchant.id })
            .containsExactly(m3.merchant.id)
        assertThat(repository.observeMerchants(MerchantFilter(groupId = lunch.id)).first().map { it.merchant.id })
            .containsExactly(m1.merchant.id, m3.merchant.id)
        assertThat(repository.observeMerchants(MerchantFilter(query = "拉面E")).first().map { it.merchant.id })
            .containsExactly(m1.merchant.id)

        // Archive excludes from default list, included when includeArchived = true
        clock.advanceByMillis(1_000L)
        repository.setArchived(m2.merchant.id, archived = true)
        assertThat(repository.observeMerchants().first().map { it.merchant.id })
            .containsExactly(m1.merchant.id, m3.merchant.id)
        assertThat(repository.observeMerchants(MerchantFilter(includeArchived = true)).first().map { it.merchant.id })
            .containsExactly(m1.merchant.id, m2.merchant.id, m3.merchant.id)
        repository.setArchived(m2.merchant.id, archived = false)
        assertThat(repository.observeMerchants().first()).hasSize(3)

        // Soft delete hides from observeMerchants and observeMerchant, restore brings it back
        clock.advanceByMillis(1_000L)
        repository.softDeleteMerchant(m3.merchant.id)
        assertThat(repository.observeMerchants(MerchantFilter(includeArchived = true)).first().map { it.merchant.id })
            .containsExactly(m1.merchant.id, m2.merchant.id)
        assertThat(repository.observeMerchant(m3.merchant.id).first()).isNull()

        clock.advanceByMillis(1_000L)
        repository.restoreMerchant(m3.merchant.id)
        assertThat(repository.observeMerchant(m3.merchant.id).first()?.merchant?.deletedAtEpochMillis).isNull()
        assertThat(repository.observeMerchants().first()).hasSize(3)

        // Permanent delete removes merchant permanently
        repository.permanentlyDeleteMerchant(m3.merchant.id)
        assertThat(repository.observeMerchant(m3.merchant.id).first()).isNull()
        assertThat(repository.observeMerchants(MerchantFilter(includeArchived = true)).first()).hasSize(2)
    }

    @Test
    fun miniProgramChannel_persistsThroughStringEnumConverterWithoutSchemaChange() = runTest {
        val created = repository.createMerchant(
            MerchantDraft(
                name = "小程序面包C",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                stance = MerchantStance.FAVORITE,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MINI_PROGRAM,
                        label = "小程序店",
                        rawTarget = "#小程序://面包店/demoC",
                        isPreferred = true,
                    ),
                ),
            )
        )

        val fetched = repository.observeMerchant(created.merchant.id).first()

        assertThat(fetched?.channels?.single()?.platform).isEqualTo(ChannelPlatform.MINI_PROGRAM)
        assertThat(fetched?.channels?.single()?.rawTarget).isEqualTo("#小程序://面包店/demoC")
        assertThat(fetched?.preferredChannel?.platform).isEqualTo(ChannelPlatform.MINI_PROGRAM)
    }

    @Test
    fun createQuickMerchant_needsOnlyNameAndSupplyMode_andStaysEditable() = runTest {
        val created = repository.createQuickMerchant("快建小馆", SupplyMode.CAMPUS_GROUP_MEAL)

        assertThat(created.merchant.name).isEqualTo("快建小馆")
        assertThat(created.merchant.supplyMode).isEqualTo(SupplyMode.CAMPUS_GROUP_MEAL)
        assertThat(created.channels).isEmpty()

        val fetched = repository.observeMerchant(created.merchant.id).first()
        assertThat(fetched?.merchant?.name).isEqualTo("快建小馆")
    }

    @Test
    fun createMerchant_onExistingMerchant_keepsChildRowsAndUpdatesMainFields() = runTest {
        val merchant = repository.createMerchant(
            MerchantDraft(
                id = "m-keep",
                name = "旧店名",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                stance = MerchantStance.TO_EXPLORE,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MEITUAN,
                        label = "美团店",
                        rawTarget = "https://dpurl.cn/keep",
                        isPreferred = true,
                    )
                ),
            )
        )

        // 发团来源
        database.watchSourceDao().upsert(
            WatchSourceEntity(
                id = "ws-keep",
                merchantId = merchant.merchant.id,
                sourceName = "午团群",
                sourceType = WatchSourceType.GROUP_CHAT,
                enabled = true,
                keywordList = StoredKeywordList(),
                createdAtEpochMillis = clock.nowEpochMillis(),
            )
        )

        // 开团活动 + 跟团订单
        val activities = GroupBuyRepository(database, clock)
        val activity = activities.upsert(
            GroupBuyActivityDraft(merchantId = merchant.merchant.id, summary = "周五团")
        )
        val orders = GroupBuyOrderRepository(database, clock)
        orders.upsert(
            GroupBuyOrderDraft(
                activityId = activity.id,
                items = listOf(GroupBuyOrderItem("贝果", 1, 900)),
            )
        )

        // 对已存在商家再次走 createMerchant（带显式 id）：主表字段被更新，子表数据不得被清空。
        val updated = repository.createMerchant(
            MerchantDraft(
                id = "m-keep",
                name = "新店名",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                stance = MerchantStance.FAVORITE,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MEITUAN,
                        label = "美团店",
                        rawTarget = "https://dpurl.cn/keep",
                        isPreferred = true,
                    )
                ),
            )
        )

        assertThat(updated.merchant.name).isEqualTo("新店名")
        assertThat(updated.merchant.stance).isEqualTo(MerchantStance.FAVORITE)
        assertThat(updated.channels).hasSize(1)
        assertThat(database.watchSourceDao().getAll()).hasSize(1)
        assertThat(activities.listActivitiesForMerchant(merchant.merchant.id)).hasSize(1)
        assertThat(orders.observeOrders().first()).hasSize(1)
    }

    @Test
    fun createMerchant_defaultsToPermanentScheduleAndStaysEligible() = runTest {
        val created = repository.createMerchant(
            MerchantDraft(
                name = "常驻店",
                supplyMode = SupplyMode.DELIVERY,
                channels = emptyList(),
            )
        )

        val merchant = repository.observeMerchant(created.merchant.id).first()!!.merchant
        assertThat(merchant.schedule).isEqualTo(MerchantSchedule.PERMANENT)
        assertThat(merchant.openOnEpochDay).isNull()
        assertThat(merchant.isEligibleForDailyPool(clock.today().toEpochDay().toInt())).isTrue()
    }

    @Test
    fun markOpenToday_writesTodayEpochDayAndExpiresOnCrossDay() = runTest {
        val created = repository.createMerchant(
            MerchantDraft(
                name = "临时出摊点",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                schedule = MerchantSchedule.TEMPORARY,
                channels = emptyList(),
            )
        )
        val id = created.merchant.id

        var profile = repository.observeMerchant(id).first()!!
        assertThat(profile.merchant.schedule).isEqualTo(MerchantSchedule.TEMPORARY)
        assertThat(profile.merchant.openOnEpochDay).isNull()
        assertThat(profile.merchant.isEligibleForDailyPool(clock.today().toEpochDay().toInt())).isFalse()

        repository.markOpenToday(id)

        profile = repository.observeMerchant(id).first()!!
        val todayEpochDay = clock.today().toEpochDay().toInt()
        assertThat(profile.merchant.openOnEpochDay).isEqualTo(todayEpochDay)
        assertThat(profile.merchant.isEligibleForDailyPool(todayEpochDay)).isTrue()

        // 跨日：次日标记日早于今天，自动退出候选池（CLOSED），无需清理任务。
        clock.advanceByMillis(25L * 60 * 60 * 1000)
        profile = repository.observeMerchant(id).first()!!
        val nextDayEpochDay = clock.today().toEpochDay().toInt()
        assertThat(profile.merchant.openOnEpochDay).isEqualTo(todayEpochDay)
        assertThat(profile.merchant.onSiteState(nextDayEpochDay)).isEqualTo(OnSiteState.CLOSED)
        assertThat(profile.merchant.isEligibleForDailyPool(nextDayEpochDay)).isFalse()
    }

    @Test
    fun updateMerchant_withoutSchedule_preservesExistingSchedule() = runTest {
        val created = repository.createMerchant(
            MerchantDraft(
                name = "临时店",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                schedule = MerchantSchedule.TEMPORARY,
                channels = emptyList(),
            )
        )

        repository.updateMerchant(
            MerchantDraft(
                id = created.merchant.id,
                name = "改名后的临时店",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = emptyList(),
            )
        )

        val after = repository.observeMerchant(created.merchant.id).first()!!
        assertThat(after.merchant.schedule).isEqualTo(MerchantSchedule.TEMPORARY)
    }
}
