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
class GroupBuyFollowReminderTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var repository: GroupBuyRepository

    private val now: Long get() = clock.nowEpochMillis()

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

    private suspend fun createMerchant(name: String, supplyMode: SupplyMode): MerchantProfile =
        merchants.createMerchant(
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
                    ),
                ),
            ),
        )

    @Test
    fun setFollowed_persistsFlagAndAlignsDisposition() = runTest {
        val merchant = createMerchant("线上吐司", SupplyMode.ONLINE_BAKERY)
        val activity = repository.upsert(
            GroupBuyActivityDraft(merchantId = merchant.merchant.id, summary = "贝果预告")
        )

        val followed = repository.setFollowed(activity.id, followed = true)
        assertThat(followed.followed).isTrue()
        assertThat(followed.disposition).isEqualTo(GroupBuyDisposition.WATCHING)

        val unfollowed = repository.setFollowed(activity.id, followed = false)
        assertThat(unfollowed.followed).isFalse()
        assertThat(unfollowed.disposition).isEqualTo(GroupBuyDisposition.PENDING)

        val reloaded = repository.observeActivities().first().first()
        assertThat(reloaded.followed).isFalse()
    }

    @Test
    fun setReminder_persistsRelativeLeadAndAbsoluteTrigger() = runTest {
        val merchant = createMerchant("线上吐司", SupplyMode.ONLINE_BAKERY)
        val activity = repository.upsert(
            GroupBuyActivityDraft(merchantId = merchant.merchant.id, summary = "贝果预告")
        )

        val relative = repository.setReminder(activity.id, leadMinutes = 30, reminderAtEpochMillis = null)
        assertThat(relative.openLeadMinutesOverride).isEqualTo(30)
        assertThat(relative.reminderAtEpochMillis).isNull()

        val absolute = repository.setReminder(activity.id, leadMinutes = null, reminderAtEpochMillis = now + 3_600_000L)
        assertThat(absolute.openLeadMinutesOverride).isNull()
        assertThat(absolute.reminderAtEpochMillis).isEqualTo(now + 3_600_000L)
    }

    @Test
    fun previewPromotion_preservesIdentityFollowAndChannelAndBecomesAccepting() = runTest {
        val merchant = createMerchant("线上吐司", SupplyMode.ONLINE_BAKERY)
        val openAt = now + 60 * 60_000L
        val preview = repository.upsertPreviewCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                openAtEpochMillis = openAt,
                summary = "明天贝果预告",
                bookingState = BookingState.UNKNOWN,
                channelEntryId = merchant.preferredChannel?.id,
            ),
        )!!
        assertThat(preview.bookingState).isEqualTo(BookingState.UNKNOWN)
        repository.setFollowed(preview.id, followed = true)

        // 未到点：不转正。
        repository.promoteDuePreviews(now)
        val stillPreview = repository.observeActivities().first().first()
        assertThat(stillPreview.id).isEqualTo(preview.id)
        assertThat(stillPreview.bookingState).isEqualTo(BookingState.UNKNOWN)
        assertThat(stillPreview.followed).isTrue()
        assertThat(stillPreview.channelEntryId).isEqualTo(merchant.preferredChannel?.id)

        // 到点：按原排期转正，身份 / 关注 / 渠道保留。
        clock.setMillis(openAt + 1_000L)
        val promoted = repository.promoteDuePreviews(clock.nowEpochMillis())
        assertThat(promoted).hasSize(1)
        val after = repository.observeActivities().first().first()
        assertThat(after.id).isEqualTo(preview.id)
        assertThat(after.bookingState).isEqualTo(BookingState.ACCEPTING)
        assertThat(after.followed).isTrue()
        assertThat(after.channelEntryId).isEqualTo(merchant.preferredChannel?.id)
    }

    @Test
    fun previewMerge_keepsExistingFollowAndReminder() = runTest {
        val merchant = createMerchant("线上吐司", SupplyMode.ONLINE_BAKERY)
        val openAt = now + 60 * 60_000L
        val preview = repository.upsertPreviewCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                openAtEpochMillis = openAt,
                summary = "明天贝果预告",
                bookingState = BookingState.UNKNOWN,
            ),
        )!!
        repository.setFollowed(preview.id, followed = true)
        repository.setReminder(preview.id, leadMinutes = 20, reminderAtEpochMillis = null)

        // 同场补说明：自动捕获合并，不覆盖用户关注与提醒。
        val merged = repository.upsertPreviewCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                openAtEpochMillis = openAt,
                summary = "明天贝果预告 · 补选品",
                bookingState = BookingState.UNKNOWN,
            ),
        )!!
        assertThat(merged.id).isEqualTo(preview.id)
        assertThat(merged.followed).isTrue()
        assertThat(merged.openLeadMinutesOverride).isEqualTo(20)
    }
}
