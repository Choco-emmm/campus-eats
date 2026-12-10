package com.campuseats.ui.merchant

import android.content.Context
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.GroupBuyOrderRepository
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantryRepository
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.setThemedContent
import com.campuseats.ui.meal.MealLedgerSection
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

/**
 * 归档后回看历史：用餐记录 / 囤货 / 活动仍按原商家名称展示，详情页各历史区块照常挂载。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantArchiveHistoryUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var records: MealRecordRepository
    private lateinit var pantry: PantryRepository
    private lateinit var activities: GroupBuyRepository
    private lateinit var orders: GroupBuyOrderRepository
    private lateinit var watchSources: WatchSourceRepository

    private val zoneId = ZoneId.of("Asia/Shanghai")

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        records = MealRecordRepository(database, clock)
        pantry = PantryRepository(database, clock)
        activities = GroupBuyRepository(database, clock)
        orders = GroupBuyOrderRepository(database, clock)
        watchSources = WatchSourceRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun archivedMerchantMealRecords_stillShowOriginalMerchantName() = runTest {
        val merchantId = seedArchivedMerchant()
        val names = merchants.observeMerchantNameIndex().first()
        val merchantRecords = records.observeRecords(merchantId).first()

        composeRule.setThemedContent {
            MealLedgerSection(
                records = merchantRecords,
                merchantNames = names,
                zoneId = zoneId,
                onEditRecord = {},
            )
        }

        composeRule.onNodeWithText("归档面馆").assertIsDisplayed()
        assertThat(names[merchantId]).isEqualTo("归档面馆")
    }

    @Test
    fun archivedMerchantDetail_keepsActivityOrderPantryAndRecordHistoryVisible() = runTest {
        val merchantId = seedArchivedMerchant()
        val profile = merchants.observeMerchant(merchantId).first()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
                pantrySlot = { mid -> Text("囤货条目：$mid") },
                recordsSlot = { mid -> Text("用餐记录：$mid") },
            )
        }

        composeRule.onNodeWithText("用餐记录：$merchantId").performScrollTo().assertIsDisplayed()
        assertThat(activities.listActivitiesForMerchant(merchantId)).hasSize(1)
        assertThat(orders.observeOrders().first()).hasSize(1)
        assertThat(pantry.observeForMerchant(merchantId).first().map { it.itemName }).containsExactly("挂面")
        assertThat(watchSources.observeAll().first().map { it.merchantId }).containsExactly(merchantId)
    }

    @Test
    fun archivedMerchant_canStillBeOpenedFromDetailRouteFlow() = runTest {
        val merchantId = seedArchivedMerchant()

        val profile = merchants.observeMerchant(merchantId).first()
        assertThat(profile).isNotNull()
        assertThat(profile!!.merchant.isArchived).isTrue()
        assertThat(profile.merchant.stance).isEqualTo(MerchantStance.FAVORITE)

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
            )
        }
        composeRule.onNodeWithTag("detail_unarchive_button").assertExists()
    }

    private suspend fun seedArchivedMerchant(): String {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "归档面馆",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                stance = MerchantStance.FAVORITE,
                channels = emptyList(),
            )
        )
        val merchantId = merchant.merchant.id
        val activity = activities.upsert(
            GroupBuyActivityDraft(merchantId = merchantId, summary = "周五牛肉面")
        )
        orders.upsert(
            GroupBuyOrderDraft(
                activityId = activity.id,
                items = listOf(GroupBuyOrderItem("牛肉面", 1, 1800)),
            )
        )
        records.upsert(
            MealRecordDraft(
                merchantId = merchantId,
                eatenAtEpochMillis = clock.nowEpochMillis(),
                itemNames = listOf("牛肉面"),
            )
        )
        pantry.upsert(
            PantryItemDraft(
                merchantId = merchantId,
                itemName = "挂面",
                quantity = 1,
                unit = "包",
                storageType = PantryStorageType.ROOM_TEMP,
            )
        )
        watchSources.save(merchantId = merchantId, sourceName = "面馆群", sourceType = WatchSourceType.GROUP_CHAT)
        merchants.setArchived(merchantId, archived = true)
        return merchantId
    }
}
