package com.campuseats.ui.groupbuy

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.BookingState
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderRepository
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.PickupPointDraft
import com.campuseats.storage.PickupPointRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.setThemedContent
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

/**
 * 同场多取餐点的界面契约：卡片列出全部可选地点，跟团订单只从活动可选点里挑实际点，
 * 默认预选该来源上次用的点，切到别的群不串味。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OrderPickupPointSelectionUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var pointRepository: PickupPointRepository
    private lateinit var sourceRepository: WatchSourceRepository
    private lateinit var activities: GroupBuyRepository
    private lateinit var orders: GroupBuyOrderRepository

    private var savedDrafts: MutableList<GroupBuyOrderDraft> = mutableListOf()

    private fun openDatabase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(now)
        merchants = MerchantRepository(database, clock)
        pointRepository = PickupPointRepository(database, clock)
        sourceRepository = WatchSourceRepository(database, clock)
        activities = GroupBuyRepository(database, clock)
        orders = GroupBuyOrderRepository(database, clock)
    }

    @After
    fun tearDown() {
        if (::database.isInitialized) database.close()
    }

    private fun profile(vararg channelLabels: String) = TestFixtures.merchantProfile(
        id = "m-1",
        name = "校园小馆",
        channelLabel = channelLabels.firstOrNull() ?: "群接龙",
        channels = channelLabels.mapIndexed { index, label ->
            ChannelEntry(
                id = "ch-${index + 1}",
                merchantId = "m-1",
                platform = ChannelPlatform.WECHAT_GROUP,
                label = label,
                rawTarget = "campus-eats://group/$label",
                isPreferred = index == 0,
                createdAtEpochMillis = now,
            )
        },
    )

    private fun activity(
        id: String,
        channelEntryId: String? = null,
        summary: String = "今日团餐",
        pickupPointId: String? = null,
        provided: List<String> = emptyList(),
    ) = GroupBuyActivity(
        id = id,
        merchantId = "m-1",
        channelEntryId = channelEntryId,
        openAtEpochMillis = now - 60_000L,
        cutoffAtEpochMillis = null,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = null,
        summary = summary,
        isClosed = false,
        disposition = GroupBuyDisposition.PENDING,
        manuallyEdited = false,
        pickupPointId = pickupPointId,
        providedPickupPointIds = provided,
        bookingState = BookingState.ACCEPTING,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    private fun point(id: String, name: String) =
        PickupPoint(id = id, name = name, aliases = emptyList(), sortOrder = 0, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)

    @Test
    fun cardListsEveryOfferedPickupPoint() {
        val cardActivity = activity(
            id = "a-1",
            pickupPointId = "pp-1",
            provided = listOf("pp-1", "pp-2", "pp-3"),
        )
        val points = listOf(point("pp-1", "三饭"), point("pp-2", "南门"), point("pp-3", "东门"))

        mountSection(
            activities = listOf(cardActivity),
            merchant = profile("三饭团餐群"),
            candidates = { points },
            nameOf = { id -> points.firstOrNull { it.id == id }?.name },
        )

        composeRule.onNodeWithTag("activity_pickup_label_a-1", useUnmergedTree = true)
            .assertTextEquals("取餐点：三饭、南门、东门")
    }

    @Test
    fun orderDialogOffersOnlyActivityPointsAndSavesChosenPoint() {        openDatabase()
        val candidatePoints = runBlocking {
            pointRepository.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
            pointRepository.upsert(PickupPointDraft(id = "pp-2", name = "南门"))
            pointRepository.upsert(PickupPointDraft(id = "pp-3", name = "东门"))
            merchants.createMerchant(
                MerchantDraft(
                    id = "m-1",
                    name = "校园小馆",
                    supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                    channels = emptyList(),
                ),
            )
            sourceRepository.save(
                merchantId = "m-1",
                sourceName = "三饭团餐群",
                sourceType = WatchSourceType.GROUP_CHAT,
                pickupPointIds = listOf("pp-1", "pp-2", "pp-3"),
            )
            supportedPickupPointsFor(
                sourceRepository.observeAll().first(),
                pointRepository.listAll(),
                "m-1",
            )
        }
        val cardActivity = runBlocking {
            activities.upsert(
                GroupBuyActivityDraft(
                    merchantId = "m-1",
                    pickupPointId = "pp-1",
                    providedPickupPointIds = listOf("pp-1", "pp-2"),
                    // 可订中场：开订时刻已到、接单中，落在默认可订段。
                    openAtEpochMillis = now - 3_600_000L,
                    bookingState = BookingState.ACCEPTING,
                ),
            )
        }

        mountSection(
            activities = listOf(cardActivity),
            merchant = profile("三饭团餐群"),
            candidates = { candidatePoints },
        )

        composeRule.onNodeWithTag("record_order_${cardActivity.id}").performScrollTo().performClick()
        // 来源支持三个点，但本场只开放两个：界外点不出现在候选里，避免保存时才被仓储拒绝。
        composeRule.onNodeWithTag("order_pickup_point_chip_pp-3").assertDoesNotExist()
        composeRule.onNodeWithTag("order_pickup_point_chip_pp-2").performScrollTo().performClick()
        composeRule.onNodeWithTag("order_item_name_0").performTextInput("贝果")
        composeRule.onNodeWithTag("order_item_price_0").performTextInput("9")
        composeRule.onNodeWithTag("order_save").performClick()

        val draft = requireNotNull(savedDrafts.lastOrNull())
        assertThat(draft.pickupPointId).isEqualTo("pp-2")
        // 落库成功证明候选与活动可选集合一致，不会再撞上「所选取餐点不属于该活动提供的取餐点」。
        val saved = runBlocking { orders.upsert(draft) }
        assertThat(saved.pickupPointId).isEqualTo("pp-2")
    }

    @Test
    fun eachActivityPreselectsItsOwnSourceLastPointAndSwitchesOnDemand() {
        openDatabase()
        runBlocking {
            pointRepository.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
            pointRepository.upsert(PickupPointDraft(id = "pp-2", name = "南门"))
            merchants.createMerchant(
                MerchantDraft(
                    id = "m-1",
                    name = "校园小馆",
                    supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                    channels = emptyList(),
                ),
            )
            sourceRepository.save(
                merchantId = "m-1",
                sourceName = "三饭团餐群",
                sourceType = WatchSourceType.GROUP_CHAT,
                pickupPointIds = listOf("pp-1", "pp-2"),
            )
            sourceRepository.save(
                merchantId = "m-1",
                sourceName = "南门甜品群",
                sourceType = WatchSourceType.GROUP_CHAT,
                pickupPointIds = listOf("pp-1", "pp-2"),
            )
        }
        // 各来源分别记下自己上次用的点，再读回带记忆的来源快照。
        val sources = runBlocking {
            val created = sourceRepository.observeAll().first()
            sourceRepository.setLastPickupPointId(
                created.first { it.sourceName == "三饭团餐群" }.id,
                "pp-1",
            )
            sourceRepository.setLastPickupPointId(
                created.first { it.sourceName == "南门甜品群" }.id,
                "pp-2",
            )
            sourceRepository.observeAll().first()
        }
        val points = listOf(point("pp-1", "三饭"), point("pp-2", "南门"))
        val lunchActivity = activity(
            id = "a-lunch",
            channelEntryId = "ch-1",
            summary = "今日团餐 三饭 18:00 前取",
            pickupPointId = "pp-1",
            provided = listOf("pp-1", "pp-2"),
        )
        val dinnerActivity = activity(
            id = "a-dinner",
            channelEntryId = "ch-2",
            summary = "南门甜品群 周五吐司团",
            pickupPointId = "pp-1",
            provided = listOf("pp-1", "pp-2"),
        )

        mountSection(
            activities = listOf(lunchActivity, dinnerActivity),
            merchant = profile("三饭团餐群", "南门甜品群"),
            candidates = { points },
            nameOf = { id -> points.firstOrNull { it.id == id }?.name },
            memoryOf = { origin ->
                // 与界面一致：活动关联入口 → 该入口名，作为定位归属来源的线索。
                activityPickupMemory(
                    watchSources = sources,
                    merchantId = origin.merchantId,
                    channelTexts = listOf("ch-1" to "三饭团餐群", "ch-2" to "南门甜品群")
                        .filter { it.first == origin.channelEntryId }
                        .map { it.second },
                    summary = origin.summary,
                )?.lastPickupPointId
            },
        )

        composeRule.onNodeWithTag("record_order_a-lunch").performScrollTo().performClick()
        composeRule.onNodeWithTag("order_pickup_point_chip_pp-1").assertIsSelected()
        composeRule.onNodeWithTag("order_pickup_point_chip_pp-2").performScrollTo().performClick()
        composeRule.onNodeWithTag("order_item_name_0").performTextInput("贝果")
        composeRule.onNodeWithTag("order_item_price_0").performTextInput("9")
        composeRule.onNodeWithTag("order_save").performClick()
        assertThat(savedDrafts.lastOrNull()?.pickupPointId).isEqualTo("pp-2")

        // 另一场活动仍预选自己来源上次用的点，没有被前一场的手动切换带走。
        composeRule.onNodeWithTag("record_order_a-dinner").performScrollTo().performClick()
        composeRule.onNodeWithTag("order_pickup_point_chip_pp-2").assertIsSelected()
        composeRule.onNodeWithTag("order_pickup_point_chip_pp-1").assertIsNotSelected()
    }

    private fun mountSection(
        activities: List<GroupBuyActivity>,
        merchant: MerchantProfile,
        candidates: () -> List<PickupPoint>,
        nameOf: (String?) -> String? = { null },
        memoryOf: (GroupBuyActivity) -> String? = { null },
    ) {
        savedDrafts = mutableListOf()
        composeRule.setThemedContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = activities,
                    leads = emptyList(),
                    merchants = listOf(merchant),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                    onSaveOrder = { savedDrafts.add(it) },
                    pickupPointsForMerchant = { candidates() },
                    rememberedPickupPointIdForActivity = memoryOf,
                    pickupPointName = nameOf,
                )
            }
        }
    }
}
