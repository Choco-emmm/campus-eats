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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ActivityChannelChoiceTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var repository: GroupBuyRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        repository = GroupBuyRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun referencedEntryResolvesLatestValue_afterMerchantRenameAndTargetChange() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                id = "m-ref",
                name = "引用店",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = listOf(
                    ChannelEntryDraft(
                        id = "c-ref",
                        platform = ChannelPlatform.WECHAT_GROUP,
                        label = "老群名",
                        rawTarget = "campus-eats://group/old",
                        isPreferred = true,
                    ),
                ),
            ),
        )
        val activity = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                channelEntryId = "c-ref",
            ),
        )

        // 商家把入口改名、改链接；活动保存的是引用 id，跳转时应取到最新值而不是快照。
        merchants.updateMerchant(
            MerchantDraft(
                id = "m-ref",
                name = "引用店",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = listOf(
                    ChannelEntryDraft(
                        id = "c-ref",
                        platform = ChannelPlatform.WECHAT_GROUP,
                        label = "新群名",
                        rawTarget = "campus-eats://group/new",
                        isPreferred = true,
                    ),
                ),
            ),
        )
        val fresh = merchants.observeMerchant(merchant.merchant.id).first()!!

        val resolved = activity.resolveChannelEntry(fresh.channels)
        assertThat(resolved?.label).isEqualTo("新群名")
        assertThat(resolved?.rawTarget).isEqualTo("campus-eats://group/new")
    }

    @Test
    fun referencedEntryMissing_fallsBackToNoneWithoutDeadLink() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                id = "m-missing",
                name = "缺失店",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = listOf(
                    ChannelEntryDraft(
                        id = "c-existing",
                        platform = ChannelPlatform.MEITUAN,
                        label = "美团",
                        rawTarget = "https://dpurl.cn/keep",
                        isPreferred = true,
                    ),
                ),
            ),
        )
        val activity = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                channelEntryId = "deleted-entry-id",
            ),
        )

        val fresh = merchants.observeMerchant(merchant.merchant.id).first()!!
        // 被引用入口已删除：回落无入口，不残留死链，也不回退到首选渠道。
        assertThat(activity.resolveChannelEntry(fresh.channels)).isNull()
    }

    @Test
    fun customEntryPersistsAndDoesNotJoinMerchantChannels() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                id = "m-custom",
                name = "专用店",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = listOf(
                    ChannelEntryDraft(
                        id = "c-preferred",
                        platform = ChannelPlatform.MEITUAN,
                        label = "美团主店",
                        rawTarget = "https://dpurl.cn/main",
                        isPreferred = true,
                    ),
                ),
            ),
        )
        val activity = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                customEntry = ActivityCustomEntry(
                    platform = ChannelPlatform.MINI_PROGRAM,
                    label = "快团团",
                    rawTarget = "tt://group/123",
                ),
            ),
        )

        val restored = repository.getActivity(activity.id)!!
        assertThat(restored.customEntry?.platform).isEqualTo(ChannelPlatform.MINI_PROGRAM)
        assertThat(restored.customEntry?.label).isEqualTo("快团团")
        assertThat(restored.customEntry?.rawTarget).isEqualTo("tt://group/123")

        val fresh = merchants.observeMerchant(merchant.merchant.id).first()!!
        // 专用入口不写入商家渠道列表。
        assertThat(fresh.channels).hasSize(1)
        assertThat(fresh.channels.none { it.rawTarget == "tt://group/123" }).isTrue()

        val resolved = restored.resolveChannelEntry(fresh.channels)
        assertThat(resolved?.label).isEqualTo("快团团")
        assertThat(resolved?.rawTarget).isEqualTo("tt://group/123")
    }
}
