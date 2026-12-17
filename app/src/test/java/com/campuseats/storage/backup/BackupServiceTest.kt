package com.campuseats.storage.backup

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.MerchantSuspectedRuleRepository
import com.campuseats.storage.SuspectedRuleCategory
import com.campuseats.storage.SuspectedRuleCandidate
import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingState
import com.campuseats.storage.ActivityCustomEntry
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.MealBookingWindow
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.DEFAULT_ADVICE_DAILY_HOUR
import com.campuseats.storage.DEFAULT_ADVICE_DAILY_MINUTE
import com.campuseats.storage.CourierType
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.GroupBuyOrderRepository
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantFilter
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantSchedule
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantryRepository
import com.campuseats.storage.PickupPointDraft
import com.campuseats.storage.PickupPointRepository
import com.campuseats.storage.PantrySpaceStatus
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.PriceCheckPlanDraft
import com.campuseats.storage.PriceCheckPlanRepository
import com.campuseats.storage.TrackedItemDraft
import com.campuseats.storage.TrackedItemRepository
import com.campuseats.storage.TrackedItemTag
import com.campuseats.storage.TimeSource
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.parser.ParseMode
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.TriggerAttachmentKind
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.AiInferredProfile
import com.campuseats.storage.AiInferredTag
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TasteProfile
import com.campuseats.storage.TasteProfileRepository
import com.campuseats.storage.TemporaryStatus
import com.campuseats.storage.UserLockedProfile
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackupServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var meals: MealRecordRepository
    private lateinit var plans: PriceCheckPlanRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var profiles: TasteProfileRepository
    private lateinit var pantry: PantryRepository
    private lateinit var tracked: TrackedItemRepository
    private lateinit var pickup: PickupPointRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var service: BackupService
    private lateinit var store: DirectoryBackupFileStore
    private val keywordStore = InMemoryLocalKeywordStore()
    private val prefsStore = InMemoryPersonalPreferencesBackupStore()

    @Before
    fun setUp() {
        database = newInMemoryDb()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        meals = MealRecordRepository(database, clock)
        plans = PriceCheckPlanRepository(database, clock)
        groupBuys = GroupBuyRepository(database, clock)
        profiles = TasteProfileRepository(database, clock)
        pantry = PantryRepository(database, clock)
        tracked = TrackedItemRepository(database, clock)
        pickup = PickupPointRepository(database, clock)
        watchSources = WatchSourceRepository(database, clock)
        service = BackupService(
            database,
            clock,
            merchants = merchants,
            profiles = profiles,
            keywords = keywordStore,
            preferences = prefsStore,
        )
        store = DirectoryBackupFileStore(File(tempFolder.root, "snapshots"))
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun newInMemoryDb(): CampusEatsDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    /** 既有历史场次（含不支持开团的形态）直接走 DAO 播种，绕过新建拦截；供备份读写校验复用。 */
    private suspend fun insertLegacyActivity(merchantId: String, summary: String): String {
        val nowMillis = clock.nowEpochMillis()
        val id = "legacy-$merchantId"
        database.groupBuyActivityDao().insertActivity(
            com.campuseats.storage.db.GroupBuyActivityEntity(
                id = id,
                merchantId = merchantId,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                channelEntryId = null,
                openAtEpochMillis = nowMillis - 3_600_000L,
                cutoffAtEpochMillis = null,
                cutoffIsEstimated = false,
                pickupAtEpochMillis = null,
                summary = summary,
                isClosed = false,
                disposition = GroupBuyDisposition.PENDING,
                manuallyEdited = false,
                openLeadMinutesOverride = null,
                cutoffLeadMinutesOverride = null,
                calendarEventId = null,
                timeSource = TimeSource.MANUAL,
                mealDateEpochDay = null,
                mealSlot = null,
                bookingKey = null,
                bookingState = BookingState.ACCEPTING,
                followed = false,
                reminderAtEpochMillis = null,
                createdAtEpochMillis = nowMillis,
                updatedAtEpochMillis = nowMillis,
            )
        )
        return id
    }

    private suspend fun seedSampleData() {
        val group = merchants.createGroup("午饭")
        val merchant = merchants.createMerchant(
            MerchantDraft(
                id = "merchant-shared-1",
                name = "同校甜品店",
                aliases = listOf("甜品店A"),
                supplyMode = SupplyMode.DELIVERY,
                stance = MerchantStance.FAVORITE,
                noteUrl = "https://example.com/private-notes",
                groupIds = setOf(group.id),
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MEITUAN,
                        label = "美团主店",
                        rawTarget = "https://dpurl.cn/shared-a",
                        isPreferred = true,
                    )
                ),
            )
        )
        meals.upsert(
            MealRecordDraft(
                merchantId = merchant.merchant.id,
                itemNames = listOf("招牌菜A"),
                paidPriceCents = 1250,
                couponNote = "神券¥5",
                reviewNote = "分量足的私人短评",
                photoPaths = listOf("/data/data/com.campuseats/files/meal_photos/meal_a.jpg"),
            )
        )
        plans.upsert(
            PriceCheckPlanDraft(
                name = "午饭比价",
                triggerMinuteOfDay = 720,
                groupId = group.id,
            )
        )
        insertLegacyActivity(merchant.merchant.id, "本周面包开团")
    }

    private suspend fun seedPantryAndTracked(merchantId: String) {
        pantry.upsert(
            PantryItemDraft(
                merchantId = merchantId,
                itemName = "辛拉面",
                quantity = 3,
                unit = "包",
                storageType = PantryStorageType.FRIDGE,
                producedOnEpochDay = 20_000,
                expiresOnEpochDay = 20_010,
                referencePriceCents = 1500,
                note = "临期优先吃",
            ),
        )
        tracked.upsert(
            TrackedItemDraft(
                merchantId = merchantId,
                itemName = "生吐司",
                tag = TrackedItemTag.STAPLE,
                targetPriceNote = "20 元以内",
            ),
        )
    }

    // ---------------------------------------------------------------------
    // 验收 1：双模式导出脱敏边界
    // ---------------------------------------------------------------------

    @Test
    fun exportTemplate_stripsStanceNotesMealsAndPhotos() = runTest {
        seedSampleData()

        val file = service.exportTemplate()
        val text = service.encode(file)

        // 顶层契约
        assertThat(file.schemaVersion).isEqualTo(BACKUP_SCHEMA_VERSION)
        assertThat(file.mode).isEqualTo(BackupMode.TEMPLATE)
        assertThat(text).contains("\"schemaVersion\": $BACKUP_SCHEMA_VERSION")

        // 白名单内的基础字段仍在
        assertThat(text).contains("同校甜品店")
        assertThat(text).contains("https://dpurl.cn/shared-a")

        // 敏感 / 私人标记一律不得出现
        assertThat(text).doesNotContain("apiKey")
        assertThat(text).doesNotContain("sk-")
        assertThat(text).doesNotContain("content://")
        assertThat(text).doesNotContain(".jpg")
        assertThat(text).doesNotContain("photoPaths")
        assertThat(text).doesNotContain("stance")
        assertThat(text).doesNotContain("noteUrl")
        assertThat(text).doesNotContain("reviewNote")
        assertThat(text).doesNotContain("couponNote")
        assertThat(text).doesNotContain("分量足的私人短评")
        assertThat(text).doesNotContain("神券¥5")

        // 模板不含用餐记录 / 查价计划 / 开团活动
        assertThat(file.meals).isEmpty()
        assertThat(file.priceCheckPlans).isEmpty()
        assertThat(file.groupBuyActivities).isEmpty()
    }

    @Test
    fun exportFull_keepsStructuredRecordsButDropsLocalPhotosAndKeys() = runTest {
        seedSampleData()

        val file = service.exportFull()
        val text = service.encode(file)

        assertThat(file.mode).isEqualTo(BackupMode.FULL)
        assertThat(file.meals).hasSize(1)
        assertThat(file.priceCheckPlans).hasSize(1)
        assertThat(file.groupBuyActivities).hasSize(1)

        // 结构化文本保留
        assertThat(text).contains("招牌菜A")
        assertThat(text).contains("分量足的私人短评")

        // 本机配图路径与任何 Key 标记不得泄漏
        assertThat(text).doesNotContain("meal_a.jpg")
        assertThat(text).doesNotContain(".jpg")
        assertThat(text).doesNotContain("content://")
        assertThat(text).doesNotContain("photoPaths")
        assertThat(text).doesNotContain("apiKey")
        assertThat(text).doesNotContain("sk-")
    }

    @Test
    fun fullBackupRoundTripsActivityTags() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                id = "m-tags",
                name = "标签店",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = emptyList(),
            )
        )
        val activity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "面包饭团团",
                tags = listOf("面包", "饭团"),
            )
        )

        val file = service.exportFull()
        assertThat(file.groupBuyActivities.single().tags).containsExactly("面包", "饭团")
        val text = service.encode(file)
        assertThat(text).contains("面包")

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        val targetStore = DirectoryBackupFileStore(File(tempFolder.root, "tags-target"))
        targetService.importFull(targetService.decode(text), FullImportMode.RESTORE, targetStore)

        val restored = GroupBuyRepository(targetDb, clock).getActivity(activity.id)!!
        assertThat(restored.tags).containsExactly("面包", "饭团")
        targetDb.close()
    }

    @Test
    fun fullBackupRoundTripsActivityChannelChoiceAllThreeStates() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                id = "m-channel",
                name = "入口店",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = listOf(
                    ChannelEntryDraft(
                        id = "c-ref",
                        platform = ChannelPlatform.WECHAT_GROUP,
                        label = "群接龙",
                        rawTarget = "campus-eats://group/ref",
                        isPreferred = true,
                    ),
                ),
            ),
        )
        val referenced = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                summary = "引用入口场次",
                channelEntryId = "c-ref",
            ),
        )
        val custom = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                summary = "专用入口场次",
                customEntry = ActivityCustomEntry(
                    platform = ChannelPlatform.MINI_PROGRAM,
                    label = "快团团",
                    rawTarget = "tt://group/456",
                ),
            ),
        )
        val none = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                summary = "无入口场次",
            ),
        )

        val file = service.exportFull()
        val text = service.encode(file)

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        val targetStore = DirectoryBackupFileStore(File(tempFolder.root, "activity-channel-target"))
        targetService.importFull(targetService.decode(text), FullImportMode.RESTORE, targetStore)

        val restoredRepo = GroupBuyRepository(targetDb, clock)
        val restoredReferenced = restoredRepo.getActivity(referenced.id)!!
        assertThat(restoredReferenced.channelEntryId).isEqualTo("c-ref")
        assertThat(restoredReferenced.customEntry).isNull()

        val restoredCustom = restoredRepo.getActivity(custom.id)!!
        assertThat(restoredCustom.channelEntryId).isNull()
        assertThat(restoredCustom.customEntry?.platform).isEqualTo(ChannelPlatform.MINI_PROGRAM)
        assertThat(restoredCustom.customEntry?.label).isEqualTo("快团团")
        assertThat(restoredCustom.customEntry?.rawTarget).isEqualTo("tt://group/456")

        val restoredNone = restoredRepo.getActivity(none.id)!!
        assertThat(restoredNone.channelEntryId).isNull()
        assertThat(restoredNone.customEntry).isNull()
        targetDb.close()
    }

    @Test
    fun fullBackupRoundTripsSessionIdentityAndBookingState() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                id = "m-session",
                name = "场次店",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            )
        )
        val activity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                summary = "备份场次",
                mealDateEpochDay = 20000,
                mealSlot = CampusMealSlot.LUNCH,
                bookingKey = "link-1",
                bookingState = BookingState.ACCEPTING,
            )
        )

        val file = service.exportFull()
        val dto = file.groupBuyActivities.single()
        assertThat(dto.mealDateEpochDay).isEqualTo(20000)
        assertThat(dto.mealSlot).isEqualTo("LUNCH")
        assertThat(dto.bookingKey).isEqualTo("link-1")
        assertThat(dto.bookingState).isEqualTo("ACCEPTING")

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        val targetStore = DirectoryBackupFileStore(File(tempFolder.root, "session-target"))
        targetService.importFull(targetService.decode(service.encode(file)), FullImportMode.RESTORE, targetStore)

        val restored = GroupBuyRepository(targetDb, clock).getActivity(activity.id)!!
        assertThat(restored.mealDateEpochDay).isEqualTo(20000)
        assertThat(restored.mealSlot).isEqualTo(CampusMealSlot.LUNCH)
        assertThat(restored.bookingKey).isEqualTo("link-1")
        assertThat(restored.bookingState).isEqualTo(BookingState.ACCEPTING)
        targetDb.close()
    }

    @Test
    fun importFull_legacyActivityWithoutSessionFields_restoresAmbiguousDefaults() = runTest {
        val legacy = """
            {
              "schemaVersion": 1,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000,
              "merchants": [{"id": "m-legacy", "name": "旧版小店", "aliases": [], "supplyMode": "DELIVERY", "channels": []}],
              "groupBuyActivities": [{"id": "a-legacy", "merchantId": "m-legacy", "summary": "旧团", "activityMode": "CAMPUS_GROUP_MEAL", "isClosed": false, "disposition": "PENDING", "createdAtEpochMillis": 1, "updatedAtEpochMillis": 1}]
            }
        """.trimIndent()

        service.importFull(service.decode(legacy), FullImportMode.MERGE, store)

        val restored = requireNotNull(groupBuys.getActivity("a-legacy"))
        assertThat(restored.mealDateEpochDay).isNull()
        assertThat(restored.mealSlot).isNull()
        assertThat(restored.bookingKey).isNull()
        assertThat(restored.bookingState).isEqualTo(BookingState.UNKNOWN)
    }

    @Test
    fun importFull_legacyActivityWithoutTags_restoresEmptyTagsAndDoesNotFail() = runTest {
        val legacy = """
            {
              "schemaVersion": 1,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000,
              "merchants": [{"id": "m-legacy", "name": "旧版小店", "aliases": [], "supplyMode": "DELIVERY", "channels": []}],
              "groupBuyActivities": [{"id": "a-legacy", "merchantId": "m-legacy", "summary": "旧团", "activityMode": "CAMPUS_GROUP_MEAL", "isClosed": false, "disposition": "PENDING", "createdAtEpochMillis": 1, "updatedAtEpochMillis": 1}]
            }
        """.trimIndent()

        service.importFull(service.decode(legacy), FullImportMode.MERGE, store)

        val restored = requireNotNull(groupBuys.getActivity("a-legacy"))
        assertThat(restored.tags).isEmpty()
    }

    @Test
    fun importFull_unknownSupplyModeCode_failsWithoutSilentFallback() = runTest {
        val legacy = """
            {
              "schemaVersion": 1,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000,
              "merchants": [{"id": "m-legacy", "name": "旧版小店", "aliases": [], "supplyMode": "NOT_A_REAL_MODE", "channels": []}],
              "groupBuyActivities": []
            }
        """.trimIndent()

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                service.importFull(service.decode(legacy), FullImportMode.MERGE, store)
            }
        }
    }

    // ---------------------------------------------------------------------
    // 验收：本地识别词表随个人全量备份往返，模板不导出
    // ---------------------------------------------------------------------

    @Test
    fun exportFull_carriesKeywordLexiconAndRestoresItOnImport() = runTest {
        val customization = LocalKeywordDto(
            open = listOf("出炉"),
            stop = listOf("关团"),
            block = listOf("广告"),
        )
        keywordStore.writeKeywords(customization)

        val file = service.exportFull()
        assertThat(file.localKeywords).isEqualTo(customization)
        val text = service.encode(file)
        assertThat(text).contains("localKeywords")
        assertThat(text).contains("出炉")

        val targetDb = newInMemoryDb()
        val targetKeywords = InMemoryLocalKeywordStore()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock), keywords = targetKeywords)
        val targetStore = DirectoryBackupFileStore(File(tempFolder.root, "target-snapshots"))

        targetService.importFull(
            targetService.decode(text),
            FullImportMode.RESTORE,
            targetStore,
        )

        assertThat(targetKeywords.readKeywords()).isEqualTo(customization)
        targetDb.close()
    }

    @Test
    fun exportTemplate_neverCarriesPersonalKeywordLexicon() = runTest {
        keywordStore.writeKeywords(LocalKeywordDto(open = listOf("出炉")))

        val file = service.exportTemplate()
        val text = service.encode(file)

        assertThat(file.localKeywords).isNull()
        assertThat(text).doesNotContain("localKeywords")
        assertThat(text).doesNotContain("出炉")
    }

    @Test
    fun importFull_legacyBackupWithoutKeywords_keepsLocalCustomization() = runTest {
        keywordStore.writeKeywords(
            LocalKeywordDto(open = listOf("出炉"), stop = listOf("截单"))
        )
        val legacy = """
            {
              "schemaVersion": 1,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000
            }
        """.trimIndent()

        service.importFull(service.decode(legacy), FullImportMode.MERGE, store)

        val after = keywordStore.readKeywords()
        assertThat(after.open).containsExactly("出炉")
        assertThat(after.stop).containsExactly("截单")
    }

    @Test
    fun importFull_legacyMiniProgramPlatforms_mapToMiniProgramAndKeepAlias() = runTest {
        val legacy = BackupFile(
            schemaVersion = BACKUP_SCHEMA_VERSION,
            mode = BackupMode.FULL,
            exportedAtEpochMillis = 1_760_000_000_000L,
            merchants = listOf(
                MerchantDto(
                    id = "m-legacy-1",
                    name = "接龙面包店",
                    aliases = emptyList(),
                    supplyMode = SupplyMode.ONLINE_BAKERY.code,
                    stance = null,
                )
            ),
            channels = listOf(
                ChannelDto(
                    id = "c-1",
                    merchantId = "m-legacy-1",
                    platform = "QUNJIELONG",
                    label = "群接龙",
                    rawTarget = "#小程序://群接龙/demoA",
                    isPreferred = true,
                ),
                ChannelDto(
                    id = "c-2",
                    merchantId = "m-legacy-1",
                    platform = "KUAITUANTUAN",
                    label = "快团团",
                    rawTarget = "#小程序://快团团/demoB",
                    isPreferred = false,
                ),
                ChannelDto(
                    id = "c-3",
                    merchantId = "m-legacy-1",
                    platform = "WECHAT_MINI_PROGRAM",
                    label = "小程序店",
                    rawTarget = "#小程序://面包店/demoC",
                    isPreferred = false,
                ),
            ),
        )

        service.importFull(legacy, FullImportMode.MERGE, store)

        val profile = merchants.observeMerchant("m-legacy-1").first()
        assertThat(profile).isNotNull()
        val channels = profile!!.channels
        assertThat(channels).hasSize(3)
        assertThat(channels.all { it.platform == ChannelPlatform.MINI_PROGRAM }).isTrue()
        val byId = channels.associateBy { it.id }
        assertThat(byId["c-1"]!!.label).isEqualTo("群接龙")
        assertThat(byId["c-1"]!!.rawTarget).isEqualTo("#小程序://群接龙/demoA")
        assertThat(byId["c-2"]!!.label).isEqualTo("快团团")
        assertThat(byId["c-3"]!!.label).isEqualTo("小程序店")
    }

    @Test
    fun importFull_legacyMiniProgramWithEmptyLabel_backfillsLegacyDisplayName() = runTest {
        val legacy = BackupFile(
            schemaVersion = BACKUP_SCHEMA_VERSION,
            mode = BackupMode.FULL,
            exportedAtEpochMillis = 1_760_000_000_000L,
            merchants = listOf(
                MerchantDto(
                    id = "m-legacy-2",
                    name = "接龙面包店",
                    aliases = emptyList(),
                    supplyMode = SupplyMode.ONLINE_BAKERY.code,
                    stance = null,
                )
            ),
            channels = listOf(
                ChannelDto(
                    id = "c-4",
                    merchantId = "m-legacy-2",
                    platform = "QUNJIELONG",
                    label = "",
                    rawTarget = "#小程序://群接龙/demoD",
                    isPreferred = true,
                ),
                ChannelDto(
                    id = "c-5",
                    merchantId = "m-legacy-2",
                    platform = "KUAITUANTUAN",
                    label = "   ",
                    rawTarget = "#小程序://快团团/demoE",
                    isPreferred = false,
                ),
                ChannelDto(
                    id = "c-6",
                    merchantId = "m-legacy-2",
                    platform = "WECHAT_MINI_PROGRAM",
                    label = "",
                    rawTarget = "#小程序://面包店/demoF",
                    isPreferred = false,
                ),
            ),
        )

        service.importFull(legacy, FullImportMode.MERGE, store)

        val profile = requireNotNull(merchants.observeMerchant("m-legacy-2").first())
        val byId = profile.channels.associateBy { it.id }
        assertThat(byId["c-4"]!!.label).isEqualTo("群接龙")
        assertThat(byId["c-5"]!!.label).isEqualTo("快团团")
        assertThat(byId["c-6"]!!.label).isEqualTo("微信小程序")
        assertThat(profile.channels.all { it.platform == ChannelPlatform.MINI_PROGRAM }).isTrue()
    }

    @Test
    fun importFull_legacyMealWithoutSlotAndUntimedRoundTripsSafely() = runTest {
        val legacy = BackupFile(
            schemaVersion = BACKUP_SCHEMA_VERSION,
            mode = BackupMode.FULL,
            exportedAtEpochMillis = 1_760_000_000_000L,
            merchants = listOf(
                MerchantDto(
                    id = "m-legacy-meal",
                    name = "旧版小馆",
                    aliases = emptyList(),
                    supplyMode = SupplyMode.DELIVERY.code,
                    stance = "FAVORITE",
                )
            ),
            meals = listOf(
                MealDto(
                    id = "r-legacy",
                    merchantId = "m-legacy-meal",
                    channelEntryId = null,
                    eatenAtEpochMillis = null,
                    itemNames = listOf("双拼"),
                    paidPriceCents = 1200,
                    // 旧备份缺 mealSlot 字段，反序列化应为 null。
                )
            ),
        )

        service.importFull(legacy, FullImportMode.MERGE, store)

        val records = meals.observeRecords("m-legacy-meal").first()
        assertThat(records).hasSize(1)
        val restored = records.single()
        assertThat(restored.eatenAtEpochMillis).isNull()
        assertThat(restored.mealSlot).isNull()
        assertThat(restored.paidPriceCents).isEqualTo(1200L)

        val profile = merchants.observeMerchant("m-legacy-meal").first()
        assertThat(profile!!.merchant.stance).isEqualTo(MerchantStance.FAVORITE)

        // 全量导出回带餐段枚举名；带餐段的记录可再次往返。
        val withSlot = MealRecordDraft(
            merchantId = "m-legacy-meal",
            mealSlot = com.campuseats.storage.MealSlot.DINNER,
            itemNames = listOf("串"),
        )
        meals.upsert(withSlot)
        val text = service.encode(service.exportFull())
        assertThat(text).contains("DINNER")
    }

    @Test
    fun unassignedMeal_roundTripsSnapshotThroughFullBackup() = runTest {
        meals.upsert(
            MealRecordDraft(
                merchantId = null,
                merchantNameSnapshot = "校门口糖水铺",
                itemNames = listOf("绿豆沙"),
                paidPriceCents = 800,
            ),
        )

        val file = service.exportFull()
        val dto = file.meals.single()
        assertThat(dto.merchantId).isNull()
        assertThat(dto.merchantNameSnapshot).isEqualTo("校门口糖水铺")

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        val targetMeals = MealRecordRepository(targetDb, clock)
        targetService.importFull(service.decode(service.encode(file)), FullImportMode.RESTORE, store)

        val restored = targetMeals.allRecords().single()
        assertThat(restored.merchantId).isNull()
        assertThat(restored.merchantNameSnapshot).isEqualTo("校门口糖水铺")
        assertThat(restored.itemNames).containsExactly("绿豆沙")
        targetDb.close()
    }

    // ---------------------------------------------------------------------
    // 验收 2：模板增量合并去重幂等、保留本地编辑
    // ---------------------------------------------------------------------
    @Test
    fun importTemplate_isIdempotentAndPreservesLocalEdits() = runTest {
        seedSampleData()
        val template = service.encode(service.exportTemplate())

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        val targetMerchants = MerchantRepository(targetDb, clock)

        // 目标库已有同 UUID 商家，但立场 / 备注是本地编辑，导入不得覆盖。
        targetMerchants.createMerchant(
            MerchantDraft(
                id = "merchant-shared-1",
                name = "同校甜品店",
                supplyMode = SupplyMode.DELIVERY,
                stance = MerchantStance.AVOID,
                noteUrl = "本地私人备注",
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MEITUAN,
                        label = "本地旧入口",
                        rawTarget = "https://local/old",
                        isPreferred = true,
                    )
                ),
            )
        )

        val first = targetService.importTemplate(targetService.decode(template))
        assertThat(first.merchantsAdded).isEqualTo(0)
        assertThat(first.groupsAdded).isEqualTo(1)
        assertThat(first.channelsAdded).isEqualTo(1)

        // 既有商家本地立场与备注保留
        val profile = targetMerchants.observeMerchant("merchant-shared-1").first()
        assertThat(profile!!.merchant.stance).isEqualTo(MerchantStance.AVOID)
        assertThat(profile.merchant.noteUrl).isEqualTo("本地私人备注")

        // 第二次导入：数量不变，幂等
        val second = targetService.importTemplate(targetService.decode(template))
        assertThat(second.merchantsAdded).isEqualTo(0)
        assertThat(second.groupsAdded).isEqualTo(0)
        assertThat(second.channelsAdded).isEqualTo(0)

        assertThat(targetDb.merchantDao().getAllMerchants()).hasSize(1)
        assertThat(targetDb.merchantDao().getAllChannels()).hasSize(2)
        assertThat(targetDb.customGroupDao().getAllGroups()).hasSize(1)

        targetDb.close()
    }

    @Test
    fun importTemplate_fallbackMatchesByPlatformAndNormalizedName() = runTest {
        seedSampleData()
        val template = service.exportTemplate()
        // 退化情形：换一个新 UUID，仅靠平台 + 规范化名称匹配
        val rewritten = template.copy(
            merchants = template.merchants.map { it.copy(id = "merchant-new-uuid") },
            channels = template.channels.map { it.copy(merchantId = "merchant-new-uuid") },
        )

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        val targetMerchants = MerchantRepository(targetDb, clock)
        targetMerchants.createMerchant(
            MerchantDraft(
                name = " 同校甜品店 ", // 带空格，规范化后应命中
                supplyMode = SupplyMode.DELIVERY,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MEITUAN,
                        rawTarget = "https://dpurl.cn/shared-a",
                        isPreferred = true,
                    )
                ),
            )
        )

        val summary = targetService.importTemplate(rewritten)
        assertThat(summary.merchantsAdded).isEqualTo(0)
        assertThat(targetDb.merchantDao().getAllMerchants()).hasSize(1)

        targetDb.close()
    }

    // ---------------------------------------------------------------------
    // 验收 3：全量备份合并 / 清空恢复 + 回滚快照
    // ---------------------------------------------------------------------

    @Test
    fun importFull_merge_addsMissingRecordsWithoutOverwritingLocalEdits() = runTest {
        seedSampleData()
        val backup = service.encode(service.exportFull())

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        val targetMerchants = MerchantRepository(targetDb, clock)
        targetMerchants.createMerchant(
            MerchantDraft(
                id = "merchant-shared-1",
                name = "同校甜品店",
                supplyMode = SupplyMode.DELIVERY,
                stance = MerchantStance.AVOID,
                noteUrl = "本地私人备注",
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MEITUAN,
                        rawTarget = "https://local/old",
                        isPreferred = true,
                    )
                ),
            )
        )

        val summary = targetService.importFull(
            targetService.decode(backup),
            FullImportMode.MERGE,
            store,
        )
        assertThat(summary.merchantsAdded).isEqualTo(0)
        assertThat(summary.mealsAdded).isEqualTo(1)
        assertThat(summary.plansAdded).isEqualTo(1)
        assertThat(summary.activitiesAdded).isEqualTo(1)

        // 增量合并执行前同样强制留存可读回的回滚快照（Spec #20）。
        assertThat(summary.snapshotName).isNotNull()
        assertThat(store.listSnapshots()).hasSize(1)
        val snapshotText = store.readSnapshot(summary.snapshotName!!)
        assertThat(snapshotText).isNotNull()
        val snapshot = targetService.decode(snapshotText!!)
        assertThat(snapshot.merchants.map { it.noteUrl }).contains("本地私人备注")

        val profile = targetMerchants.observeMerchant("merchant-shared-1").first()
        assertThat(profile!!.merchant.stance).isEqualTo(MerchantStance.AVOID)
        assertThat(profile.merchant.noteUrl).isEqualTo("本地私人备注")

        targetDb.close()
    }

    @Test
    fun restoreFull_writesReadableSnapshotBeforeClearingDatabase() = runTest {
        seedSampleData()
        val backup = service.encode(service.exportFull())

        // 目标库先放一批「本地」数据，清空恢复后应被备份内容替换
        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        val targetMerchants = MerchantRepository(targetDb, clock)
        targetMerchants.createMerchant(
            MerchantDraft(
                name = "即将被替换的本地店",
                supplyMode = SupplyMode.DELIVERY,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WEIDIAN,
                        rawTarget = "https://weidian.com/?userid=1",
                        isPreferred = true,
                    )
                ),
            )
        )

        val summary = targetService.importFull(
            targetService.decode(backup),
            FullImportMode.RESTORE,
            store,
        )

        // 回滚快照已落盘且可读回关键字数据
        assertThat(store.listSnapshots()).hasSize(1)
        assertThat(summary.snapshotName).isNotNull()
        val snapshotText = store.readSnapshot(summary.snapshotName!!)
        assertThat(snapshotText).isNotNull()
        val snapshot = targetService.decode(snapshotText!!)
        assertThat(snapshot.merchants.map { it.name }).contains("即将被替换的本地店")

        // 库内容已替换为备份内容
        val merchants = targetDb.merchantDao().getAllMerchants()
        assertThat(merchants.map { it.name }).containsExactly("同校甜品店")
        assertThat(targetDb.mealRecordDao().getAllRecords()).hasSize(1)
        assertThat(targetDb.priceCheckPlanDao().getAllPlans()).hasSize(1)
        assertThat(targetDb.groupBuyActivityDao().getAllActivities()).hasSize(1)

        targetDb.close()
    }

    @Test
    fun restoreFull_abortsWithoutClearingWhenSnapshotIsUnreadable() = runTest {
        seedSampleData()
        val backup = service.exportFull()

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        val targetMerchants = MerchantRepository(targetDb, clock)
        targetMerchants.createMerchant(
            MerchantDraft(
                name = "必须保留的本地店",
                supplyMode = SupplyMode.DELIVERY,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WEIDIAN,
                        rawTarget = "https://weidian.com/?userid=2",
                        isPreferred = true,
                    )
                ),
            )
        )

        val failingStore = object : BackupFileStore {
            override suspend fun writeSnapshot(name: String, content: String): String = name
            override suspend fun readSnapshot(name: String): String? = null
            override suspend fun listSnapshots(): List<String> = emptyList()
        }

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                targetService.importFull(backup, FullImportMode.RESTORE, failingStore)
            }
        }

        // 快照不可读 → 不清库，本地数据原样保留
        assertThat(targetDb.merchantDao().getAllMerchants().map { it.name })
            .containsExactly("必须保留的本地店")

        targetDb.close()
    }

    @Test
    fun fullBackupRoundTripsMerchantNotesAndGroupBuyOrders() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "吐司专门店",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                notes = "微辣就很辣 / 周五不上新",
                lunchBookingWindow = com.campuseats.storage.MealBookingWindow(
                    openMinuteOfDay = 19 * 60,
                    cutoffMinuteOfDay = 10 * 60 + 30,
                    openDayOffset = 1,
                ),
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WEIDIAN,
                        rawTarget = "https://weidian.com/?userid=toast",
                        isPreferred = true,
                    )
                ),
            )
        )
        val activity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "周五吐司团",
                disposition = com.campuseats.storage.GroupBuyDisposition.JOINED,
            )
        )
        GroupBuyOrderRepository(database, clock).upsert(
            GroupBuyOrderDraft(
                activityId = activity.id,
                items = listOf(GroupBuyOrderItem("生吐司", 2, 1800)),
                totalPaidCents = 3200,
                courier = CourierType.SF_EXPRESS_COLD,
                origin = "杭州",
                shipDateEpochDay = 20_000L,
                notes = "切 6 片 / 放自提柜",
            )
        )

        val file = service.exportFull()
        assertThat(file.merchants.single().notes).isEqualTo("微辣就很辣 / 周五不上新")
        assertThat(file.groupBuyOrders).hasSize(1)
        val text = service.encode(file)
        assertThat(text).contains("切 6 片 / 放自提柜")
        assertThat(text).doesNotContain("photoPaths")

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        val summary = targetService.importFull(
            targetService.decode(text),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snapshots-restored")),
        )

        assertThat(summary.ordersAdded).isEqualTo(1)
        assertThat(targetDb.merchantDao().getAllMerchants().single().notes)
            .isEqualTo("微辣就很辣 / 周五不上新")
        val restoredMerchant = MerchantRepository(targetDb, clock).observeMerchant(merchant.merchant.id).first()!!
        assertThat(restoredMerchant.merchant.lunchBookingWindow.cutoffMinuteOfDay).isEqualTo(10 * 60 + 30)
        assertThat(restoredMerchant.merchant.lunchBookingWindow.openDayOffset).isEqualTo(1)
        val restored = GroupBuyOrderRepository(targetDb, clock).observeOrders().first().single()
        assertThat(restored.notes).isEqualTo("切 6 片 / 放自提柜")
        assertThat(restored.totalPaidCents).isEqualTo(3200)
        assertThat(restored.courier).isEqualTo(CourierType.SF_EXPRESS_COLD)
        targetDb.close()
    }

    @Test
    fun lockedPickupAndLearningHistorySurviveBothImportsButStayOutOfTemplates() = runTest {
        pickup.upsert(PickupPointDraft(id = "north", name = "北门"))
        val id = merchants.createMerchant(
            MerchantDraft(
                name = "午餐店", supplyMode = SupplyMode.CAMPUS_GROUP_MEAL, channels = emptyList(),
                bookingWindowRules = listOf(
                    BookingWindowRule(id = "lunch", slot = CampusMealSlot.LUNCH, pickupMinuteOfDay = 720),
                ),
            ),
        ).merchant.id
        merchants.replaceDefaultPickupPointIds(id, listOf("north"))
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = id, summary = "午餐", providedPickupPointIds = listOf("north"),
                actualPickupPointId = "north", pickupNote = "取两份",
            ),
        )
        val rules = MerchantSuspectedRuleRepository(database, clock)
        val candidates = listOf(
            SuspectedRuleCandidate(SuspectedRuleCategory.WEEKDAY, "周三出摊"),
            SuspectedRuleCandidate(SuspectedRuleCategory.PICKUP_POINT, "北门"),
        )
        rules.mergeCandidates(id, candidates)
        rules.ignore(id, rules.listActive(id).single { it.text == "北门" }.id)
        val template = service.encode(service.exportTemplate())
        listOf("north", "周三出摊", "北门", "取两份", "pickupMinuteOfDay").forEach {
            assertThat(template).doesNotContain(it)
        }

        val text = service.encode(service.exportFull())
        for (mode in FullImportMode.entries) {
            val db = newInMemoryDb()
            val repo = MerchantRepository(db, clock)
            BackupService(db, clock, repo).importFull(service.decode(text), mode, store)
            val merchant = repo.getMerchant(id)!!.merchant
            assertThat(merchant.bookingWindowRules.single().pickupMinuteOfDay).isEqualTo(720)
            assertThat(merchant.defaultPickupPointIds).containsExactly("north")
            val activity = GroupBuyRepository(db, clock).observeActivities().first().single()
            assertThat(activity.actualPickupPointId).isEqualTo("north")
            assertThat(activity.pickupNote).isEqualTo("取两份")
            val restored = MerchantSuspectedRuleRepository(db, clock)
            assertThat(restored.listAll(id)).containsExactlyElementsIn(rules.listAll(id))
            assertThat(restored.mergeCandidates(id, candidates).map { it.text }).containsExactly("周三出摊")
            db.close()
        }
    }

    @Test
    fun fullBackupRoundTripsBookingWindowRules() = runTest {
        val breakfast = BookingWindowRule(
            id = "breakfast", slot = CampusMealSlot.BREAKFAST, openDayOffset = 2, cutoffDayOffset = 1,
            openMinuteOfDay = 1140, cutoffMinuteOfDay = 1320, pickupMinuteOfDay = 270,
            repeat = BookingRepeat.MONTHLY, monthDays = listOf(1, 15),
        )
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "规则窗口店",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                bookingWindowRules = listOf(
                    breakfast,
                    BookingWindowRule(
                        id = "rule-lunch",
                        slot = CampusMealSlot.LUNCH,
                        repeat = BookingRepeat.DAILY,
                        openMinuteOfDay = 11 * 60,
                        cutoffMinuteOfDay = 12 * 60 + 30,
                    ),
                    BookingWindowRule(
                        id = "rule-dinner",
                        slot = CampusMealSlot.DINNER,
                        repeat = BookingRepeat.WEEKLY,
                        weekDays = listOf(1, 3, 5),
                        openMinuteOfDay = 17 * 60 + 30,
                        cutoffMinuteOfDay = 19 * 60,
                        openDayOffset = 1,
                    ),
                ),
                channels = emptyList(),
            ),
        )

        val activity = groupBuys.upsert(
            GroupBuyActivityDraft(merchantId = merchant.merchant.id, mealSlot = CampusMealSlot.BREAKFAST, mealDateEpochDay = 20000),
        )
        val file = service.exportFull()
        val text = service.encode(file)

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        targetService.importFull(
            targetService.decode(text),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snapshots-rules")),
        )

        val restored = MerchantRepository(targetDb, clock).observeMerchant(merchant.merchant.id).first()!!
        val rules = restored.merchant.bookingWindowRules
        val restoredActivity = GroupBuyRepository(targetDb, clock).getActivity(activity.id)!!
        assertThat(restoredActivity.mealSlot).isEqualTo(CampusMealSlot.BREAKFAST)
        assertThat(restoredActivity.mealDateEpochDay).isEqualTo(20000)
        assertThat(rules).contains(breakfast)
        assertThat(rules).hasSize(3)
        val lunch = rules.single { it.slot == CampusMealSlot.LUNCH }
        assertThat(lunch.repeat).isEqualTo(BookingRepeat.DAILY)
        assertThat(lunch.openMinuteOfDay).isEqualTo(11 * 60)
        assertThat(lunch.cutoffMinuteOfDay).isEqualTo(12 * 60 + 30)
        val dinner = rules.single { it.slot == CampusMealSlot.DINNER }
        assertThat(dinner.repeat).isEqualTo(BookingRepeat.WEEKLY)
        assertThat(dinner.weekDays).containsExactly(1, 3, 5)
        assertThat(dinner.openDayOffset).isEqualTo(1)
        targetDb.close()
    }

    @Test
    fun importFull_legacyLunchDinnerWindows_convertedToDailyRules() = runTest {
        val legacyJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val legacy = BackupFile(
            schemaVersion = BACKUP_SCHEMA_VERSION,
            mode = BackupMode.FULL,
            exportedAtEpochMillis = 1_760_000_000_000L,
            merchants = listOf(
                MerchantDto(
                    id = "m-legacy-window",
                    name = "旧窗口店",
                    aliases = emptyList(),
                    supplyMode = SupplyMode.CAMPUS_GROUP_MEAL.code,
                    stance = null,
                    lunchBookingWindow = legacyJson.encodeToString(
                        MealBookingWindow(openMinuteOfDay = 11 * 60, cutoffMinuteOfDay = 12 * 60 + 30, openDayOffset = 1),
                    ),
                    dinnerBookingWindow = legacyJson.encodeToString(
                        MealBookingWindow(openMinuteOfDay = 17 * 60 + 30, cutoffMinuteOfDay = 19 * 60),
                    ),
                ),
            ),
        )

        service.importFull(legacy, FullImportMode.MERGE, store)

        val profile = merchants.observeMerchant("m-legacy-window").first()!!
        val rules = profile.merchant.bookingWindowRules
        assertThat(rules).hasSize(2)
        val lunch = rules.single { it.slot == CampusMealSlot.LUNCH }
        assertThat(lunch.repeat).isEqualTo(BookingRepeat.DAILY)
        assertThat(lunch.openMinuteOfDay).isEqualTo(11 * 60)
        assertThat(lunch.openDayOffset).isEqualTo(1)
        val dinner = rules.single { it.slot == CampusMealSlot.DINNER }
        assertThat(dinner.cutoffMinuteOfDay).isEqualTo(19 * 60)
        // 旧午 / 晚窗口投影仍可读，兼容既有展示。
        assertThat(profile.merchant.lunchBookingWindow.isConfigured).isTrue()
        assertThat(profile.merchant.dinnerBookingWindow.isConfigured).isTrue()
    }

    @Test
    fun fullBackupRoundTripsActivityOrderPickupPointAndSourceLastMemory() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(name = "吐司店", supplyMode = SupplyMode.ONLINE_BAKERY, channels = emptyList()),
        )
        pickup.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        val source = watchSources.save(
            merchantId = merchant.merchant.id,
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = listOf("pp-1"),
        )
        watchSources.setLastPickupPointId(source.id, "pp-1")
        val activity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "周五团",
                pickupPointId = "pp-1",
            ),
        )
        val orders = GroupBuyOrderRepository(database, clock)
        orders.upsert(
            GroupBuyOrderDraft(
                activityId = activity.id,
                items = listOf(GroupBuyOrderItem("吐司", 1, 800)),
                pickupPointId = "pp-1",
            ),
        )

        val file = service.exportFull()
        assertThat(file.groupBuyActivities.single().pickupPointId).isEqualTo("pp-1")
        assertThat(file.groupBuyOrders.single().pickupPointId).isEqualTo("pp-1")
        assertThat(file.watchSources.single().lastPickupPointId).isEqualTo("pp-1")

        val text = service.encode(file)
        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        targetService.importFull(
            targetService.decode(text),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snap-pickup-rt")),
        )

        val restoredActivity = GroupBuyRepository(targetDb, clock).observeActivities().first().single()
        val restoredOrder = GroupBuyOrderRepository(targetDb, clock).observeOrders().first().single()
        val restoredSource = WatchSourceRepository(targetDb, clock).observeAll().first().single()
        assertThat(restoredActivity.pickupPointId).isEqualTo("pp-1")
        assertThat(restoredOrder.pickupPointId).isEqualTo("pp-1")
        assertThat(restoredSource.lastPickupPointId).isEqualTo("pp-1")
        assertThat(targetDb.sourcePickupPointDao().listPointIdsForSource(source.id))
            .containsExactly("pp-1")
        targetDb.close()
    }

    @Test
    fun fullBackupRoundTripsActivityProvidedPointsAndOrderActualPoint() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(name = "吐司店", supplyMode = SupplyMode.CAMPUS_GROUP_MEAL, channels = emptyList()),
        )
        pickup.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        pickup.upsert(PickupPointDraft(id = "pp-2", name = "南门"))
        val activity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "周五团",
                pickupPointId = "pp-1",
                providedPickupPointIds = listOf("pp-1", "pp-2"),
            ),
        )
        GroupBuyOrderRepository(database, clock).upsert(
            GroupBuyOrderDraft(
                activityId = activity.id,
                items = listOf(GroupBuyOrderItem("吐司", 1, 800)),
                pickupPointId = "pp-2",
            ),
        )

        val file = service.exportFull()
        assertThat(file.groupBuyActivities.single().providedPickupPointIds).containsExactly("pp-1", "pp-2")
        assertThat(file.groupBuyOrders.single().pickupPointId).isEqualTo("pp-2")

        val text = service.encode(file)
        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        targetService.importFull(
            targetService.decode(text),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snap-provided-rt")),
        )

        val restoredActivity = GroupBuyRepository(targetDb, clock).observeActivities().first().single()
        val restoredOrder = GroupBuyOrderRepository(targetDb, clock).observeOrders().first().single()
        assertThat(restoredActivity.providedPickupPointIds).containsExactly("pp-1", "pp-2")
        assertThat(restoredActivity.pickupPointId).isEqualTo("pp-1")
        assertThat(restoredOrder.pickupPointId).isEqualTo("pp-2")
        targetDb.close()
    }

    @Test
    fun legacyBackupWithoutProvidedField_restoresPrimaryAndRawWithoutCrash() = runTest {
        val legacy = """
            {
              "schemaVersion": 1,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000,
              "merchants": [
                {"id": "m-legacy", "name": "旧版小店", "aliases": [], "supplyMode": "CAMPUS_GROUP_MEAL"}
              ],
              "pickupPoints": [
                {"id": "pp-1", "name": "三饭", "aliases": [], "sortOrder": 0, "createdAtEpochMillis": 1, "updatedAtEpochMillis": 1}
              ],
              "groupBuyActivities": [
                {
                  "id": "a-1",
                  "merchantId": "m-legacy",
                  "activityMode": "CAMPUS_GROUP_MEAL",
                  "summary": "旧团",
                  "isClosed": false,
                  "disposition": "PENDING",
                  "pickupPointId": "pp-1",
                  "pickupPointRaw": "三饭",
                  "createdAtEpochMillis": 1,
                  "updatedAtEpochMillis": 1
                }
              ],
              "groupBuyOrders": [
                {
                  "id": "o-1",
                  "activityId": "a-1",
                  "items": [{"name": "吐司", "quantity": 1, "unitPriceCents": 800}],
                  "totalPaidCents": 800,
                  "totalManuallyOverridden": false,
                  "pickupPointId": "pp-1",
                  "pickupPointRaw": "三饭",
                  "createdAtEpochMillis": 1,
                  "updatedAtEpochMillis": 1
                }
              ]
            }
        """.trimIndent()

        val file = service.decode(legacy)
        assertThat(file.groupBuyActivities.single().providedPickupPointIds).isEmpty()

        service.importFull(file, FullImportMode.MERGE, store)

        val restoredActivity = GroupBuyRepository(database, clock).observeActivities().first().single()
        assertThat(restoredActivity.pickupPointId).isEqualTo("pp-1")
        assertThat(restoredActivity.pickupPointRaw).isEqualTo("三饭")
        // 旧备份无多点字段：主点回填为唯一提供点，订单实际点原样接续。
        assertThat(restoredActivity.providedPickupPointIds).containsExactly("pp-1")
        val restoredOrder = GroupBuyOrderRepository(database, clock).observeOrders().first().single()
        assertThat(restoredOrder.pickupPointId).isEqualTo("pp-1")
    }

    @Test
    fun fullBackupRoundTripsRetailBrandAndNewPlatforms() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "农心",
                supplyMode = SupplyMode.RETAIL_BRAND,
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

        val text = service.encode(service.exportFull())

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        targetService.importFull(
            targetService.decode(text),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snapshots-restored-retail")),
        )

        val restored = MerchantRepository(targetDb, clock).observeMerchant(merchant.merchant.id).first()
        assertThat(restored?.merchant?.supplyMode).isEqualTo(SupplyMode.RETAIL_BRAND)
        assertThat(restored?.channels?.map { it.platform })
            .containsExactly(
                ChannelPlatform.TAOBAO_TMALL,
                ChannelPlatform.JD,
                ChannelPlatform.PDD,
                ChannelPlatform.OFFLINE_MARKET,
            ).inOrder()
        targetDb.close()
    }

    @Test
    fun fullBackupRoundTripsPantryItemsAndTrackedItems() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "超市货架",
                supplyMode = SupplyMode.RETAIL_BRAND,
                channels = emptyList(),
            ),
        )
        seedPantryAndTracked(merchant.merchant.id)

        val text = service.encode(service.exportFull())

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        targetService.importFull(
            targetService.decode(text),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snapshots-pantry")),
        )

        val pantryRows = targetDb.pantryItemDao().getAll()
        assertThat(pantryRows).hasSize(1)
        val restoredPantry = pantryRows.single()
        assertThat(restoredPantry.itemName).isEqualTo("辛拉面")
        assertThat(restoredPantry.quantity).isEqualTo(3)
        assertThat(restoredPantry.unit).isEqualTo("包")
        assertThat(restoredPantry.storageType).isEqualTo(PantryStorageType.FRIDGE)
        assertThat(restoredPantry.expiresOnEpochDay).isEqualTo(20_010)
        assertThat(restoredPantry.note).isEqualTo("临期优先吃")

        val trackedRows = targetDb.trackedItemDao().getAll()
        assertThat(trackedRows).hasSize(1)
        val restoredTracked = trackedRows.single()
        assertThat(restoredTracked.itemName).isEqualTo("生吐司")
        assertThat(restoredTracked.tag).isEqualTo(TrackedItemTag.STAPLE)
        assertThat(restoredTracked.targetPriceNote).isEqualTo("20 元以内")
        targetDb.close()
    }

    @Test
    fun exportTemplate_stripsPantryButKeepsTrackedItems() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "同校商超",
                supplyMode = SupplyMode.RETAIL_BRAND,
                channels = emptyList(),
            ),
        )
        seedPantryAndTracked(merchant.merchant.id)

        val file = service.exportTemplate()
        val text = service.encode(file)

        assertThat(file.pantryItems).isEmpty()
        assertThat(file.trackedItems).hasSize(1)
        // 关注单品随模板带出；私人囤货库存信息一律不得进入模板。
        assertThat(text).contains("生吐司")
        assertThat(text).doesNotContain("辛拉面")
        assertThat(text).doesNotContain("pantryItems")
        assertThat(text).doesNotContain("临期优先吃")
    }

    @Test
    fun decodeLegacyBackupWithoutPantryAndTrackedItems_keepsDefaultsAndImportsSafely() = runTest {
        val legacy = """
            {
              "schemaVersion": 1,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000,
              "merchants": [
                {"id": "m-legacy-pantry", "name": "旧版小店", "aliases": [], "supplyMode": "DELIVERY"}
              ]
            }
        """.trimIndent()

        val file = service.decode(legacy)
        assertThat(file.pantryItems).isEmpty()
        assertThat(file.trackedItems).isEmpty()

        service.importFull(file, FullImportMode.MERGE, store)
        assertThat(requireNotNull(merchants.observeMerchant("m-legacy-pantry").first())).isNotNull()
    }

    @Test
    fun fullBackupStripsOrderScreenshotPathsButKeepsNotes() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "截图团",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WEIDIAN,
                        rawTarget = "https://weidian.com/?userid=shots",
                        isPreferred = true,
                    )
                ),
            )
        )
        val activity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "截图团",
                disposition = com.campuseats.storage.GroupBuyDisposition.JOINED,
            )
        )
        GroupBuyOrderRepository(database, clock).upsert(
            GroupBuyOrderDraft(
                activityId = activity.id,
                items = listOf(GroupBuyOrderItem("生吐司", 1, 1800)),
                notes = "照图切",
                orderImagePaths = listOf("/data/private/order-a.jpg", "/data/private/order-b.jpg"),
            )
        )

        val text = service.encode(service.exportFull())

        assertThat(text).contains("照图切")
        assertThat(text).doesNotContain("order-a.jpg")
        assertThat(text).doesNotContain("orderImagePaths")
        assertThat(text).doesNotContain("/data/private")

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        targetService.importFull(
            targetService.decode(text),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snapshots-images")),
        )
        val restored = GroupBuyOrderRepository(targetDb, clock).observeOrders().first().single()
        assertThat(restored.notes).isEqualTo("照图切")
        assertThat(restored.orderImagePaths).isEmpty()
        targetDb.close()
    }

    @Test
    fun decodeLegacyBackupWithoutNotesAndOrdersKeepsDefaults() {
        val legacy = """
            {
              "schemaVersion": 1,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000,
              "merchants": [
                {
                  "id": "m-legacy",
                  "name": "旧版商家",
                  "aliases": [],
                  "supplyMode": "DELIVERY",
                  "stance": "TO_EXPLORE",
                  "noteUrl": null
                }
              ]
            }
        """.trimIndent()

        val file = service.decode(legacy)

        assertThat(file.merchants.single().notes).isNull()
        assertThat(file.groupBuyOrders).isEmpty()
    }

    // ---------------------------------------------------------------------
    // 验收：饮食偏好与排除标记随双模式备份导出 / 恢复 / 旧版兼容
    // ---------------------------------------------------------------------

    private suspend fun seedProfileAndExcludedMeal() {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "画像馆",
                supplyMode = SupplyMode.DELIVERY,
                channels = emptyList(),
            ),
        )
        profiles.persistRestored(
            TasteProfile(
                userLocked = UserLockedProfile(
                    hardTaboos = listOf("香菜"),
                    lockedLikes = listOf("清汤"),
                    temporaryStatuses = listOf(TemporaryStatus("t1", "最近减脂", expiresAtEpochMillis = null)),
                ),
                aiInferred = AiInferredProfile(
                    inferredLikes = listOf(AiInferredTag("米饭", evidenceCount = 3, lastSeenEpochMillis = 1)),
                    summary = "清淡口",
                ),
                suppressedTags = listOf("葱", "姜"),
                previousAiSnapshot = AiInferredProfile(summary = "旧快照"),
            ),
        )
        meals.upsert(
            MealRecordDraft(
                merchantId = merchant.merchant.id,
                itemNames = listOf("火锅"),
                excludeFromTasteProfile = true,
            ),
        )
        meals.upsert(
            MealRecordDraft(
                merchantId = merchant.merchant.id,
                itemNames = listOf("沙拉"),
                excludeFromTasteProfile = false,
            ),
        )
    }

    @Test
    fun exportTemplate_neverCarriesTasteProfile() = runTest {
        seedProfileAndExcludedMeal()

        val file = service.exportTemplate()
        val text = service.encode(file)

        assertThat(file.tasteProfile).isNull()
        assertThat(text).doesNotContain("tasteProfile")
        assertThat(text).doesNotContain("suppressedTags")
        assertThat(text).doesNotContain("previousAiSnapshot")
        // 个人忌口 / 偏好 / 临时状态文本不得随模板泄露
        assertThat(text).doesNotContain("香菜")
        assertThat(text).doesNotContain("清汤")
        assertThat(text).doesNotContain("最近减脂")
    }

    @Test
    fun exportFull_carriesProfileAndExclusionFlagsButDropsSnapshot() = runTest {
        seedProfileAndExcludedMeal()

        val file = service.exportFull()
        val text = service.encode(file)

        val dto = requireNotNull(file.tasteProfile)
        assertThat(dto.userLocked.hardTaboos).containsExactly("香菜")
        assertThat(dto.userLocked.lockedLikes).containsExactly("清汤")
        assertThat(dto.userLocked.temporaryStatuses.map { it.label }).containsExactly("最近减脂")
        assertThat(dto.aiInferred.inferredLikes.map { it.tag }).containsExactly("米饭")
        assertThat(dto.aiInferred.summary).isEqualTo("清淡口")
        assertThat(dto.suppressedTags).containsExactly("葱", "姜")

        // 单步回滚快照属临时状态，不进入备份文件
        assertThat(text).doesNotContain("previousAiSnapshot")
        assertThat(text).doesNotContain("旧快照")

        val records = file.meals
        assertThat(records).hasSize(2)
        assertThat(records.first { it.excludeFromTasteProfile }.itemNames).containsExactly("火锅")
        assertThat(records.count { !it.excludeFromTasteProfile }).isEqualTo(1)
    }

    @Test
    fun restoreFull_roundTripsProfileAndExclusionFlags() = runTest {
        seedProfileAndExcludedMeal()
        val backup = service.encode(service.exportFull())

        val targetDb = newInMemoryDb()
        val targetProfiles = TasteProfileRepository(targetDb, clock)
        val targetService = BackupService(
            targetDb,
            clock,
            MerchantRepository(targetDb, clock),
            profiles = targetProfiles,
        )
        targetService.importFull(
            targetService.decode(backup),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snapshots-profile")),
        )

        val restored = targetProfiles.profile()
        assertThat(restored.userLocked.hardTaboos).containsExactly("香菜")
        assertThat(restored.userLocked.lockedLikes).containsExactly("清汤")
        assertThat(restored.aiInferred.inferredLikes.map { it.tag }).containsExactly("米饭")
        assertThat(restored.suppressedTags).containsExactly("葱", "姜")
        assertThat(restored.previousAiSnapshot).isNull()

        val records = targetDb.mealRecordDao().getAllRecords()
        assertThat(records).hasSize(2)
        val excluded = records.first { it.excludeFromTasteProfile }
        val included = records.first { !it.excludeFromTasteProfile }
        assertThat(excluded.itemNames).containsExactly("火锅")
        assertThat(included.itemNames).containsExactly("沙拉")

        targetDb.close()
    }

    @Test
    fun importFull_legacyBackupWithoutProfileAndFlags_initializesSafely() = runTest {
        val legacy = """
            {
              "schemaVersion": 1,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000,
              "merchants": [
                {
                  "id": "m-legacy-profile",
                  "name": "旧版小馆",
                  "aliases": [],
                  "supplyMode": "DELIVERY"
                }
              ],
              "meals": [
                {
                  "id": "r-legacy-profile",
                  "merchantId": "m-legacy-profile",
                  "itemNames": ["双拼"]
                }
              ]
            }
        """.trimIndent()

        service.importFull(service.decode(legacy), FullImportMode.RESTORE, store)

        val restoredProfile = profiles.profile()
        assertThat(restoredProfile.userLocked.hardTaboos).isEmpty()
        assertThat(restoredProfile.suppressedTags).isEmpty()

        val records = meals.observeRecords("m-legacy-profile").first()
        assertThat(records).hasSize(1)
        assertThat(records.single().excludeFromTasteProfile).isFalse()
    }

    @Test
    fun fullBackupRoundTripsPickupPoints() = runTest {
        pickup.upsert(PickupPointDraft(name = "三饭", aliases = listOf("三饭自提点")))
        pickup.upsert(PickupPointDraft(name = "南门", aliases = listOf("南区南门")))

        val file = service.exportFull()
        assertThat(file.pickupPoints).hasSize(2)
        val text = service.encode(file)
        assertThat(text).contains("三饭自提点")
        assertThat(text).contains("南区南门")

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        targetService.importFull(
            targetService.decode(text),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snapshots-pickup")),
        )

        val restored = targetDb.pickupPointDao().getAll().map { it.toDomain() }
        assertThat(restored).hasSize(2)
        val byName = restored.associateBy { it.name }
        assertThat(byName["三饭"]!!.aliases).containsExactly("三饭自提点")
        assertThat(byName["南门"]!!.aliases).containsExactly("南区南门")
        targetDb.close()
    }

    @Test
    fun exportTemplate_stripsPersonalPickupPoints() = runTest {
        pickup.upsert(PickupPointDraft(name = "宿舍", aliases = listOf("宿舍楼下")))

        val file = service.exportTemplate()
        val text = service.encode(file)

        assertThat(file.pickupPoints).isEmpty()
        assertThat(text).doesNotContain("宿舍楼下")
    }

    @Test
    fun decodeLegacyBackupWithoutPickupPoints_defaultsEmptyAndImportsSafely() = runTest {
        val legacy = """
            {
              "schemaVersion": 1,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000,
              "merchants": [
                {"id": "m-legacy-pickup", "name": "旧版小店", "aliases": [], "supplyMode": "DELIVERY"}
              ]
            }
        """.trimIndent()

        val file = service.decode(legacy)
        assertThat(file.pickupPoints).isEmpty()

        service.importFull(file, FullImportMode.MERGE, store)
        assertThat(pickup.observeAll().first()).isEmpty()
        assertThat(requireNotNull(merchants.observeMerchant("m-legacy-pickup").first())).isNotNull()
    }


    // ---------------------------------------------------------------------
    // 验收：三温区空间配置与 AI 采购建议自动生成偏好随全量备份往返，旧版安全回退
    // ---------------------------------------------------------------------

    @Test
    fun fullBackupRoundTripsPantrySpaceConfigsAndAdviceAutoGenerate() = runTest {
        prefsStore.writeSpaceConfigs(
            listOf(
                PantrySpaceConfigDto(
                    storageType = PantryStorageType.FRIDGE.name,
                    status = PantrySpaceStatus.PLENTY.name,
                    softItemCap = 6,
                    capacityNote = "两层搁架",
                ),
                PantrySpaceConfigDto(
                    storageType = PantryStorageType.FREEZER.name,
                    status = PantrySpaceStatus.FULL.name,
                    softItemCap = null,
                    capacityNote = null,
                ),
            )
        )
        prefsStore.writeAdviceAutoGenerate(
            AdviceAutoGenerateDto(
                autoGenerateEnabled = true,
                dailyHour = 21,
                dailyMinute = 30,
                notifyEnabled = false,
            )
        )

        val file = service.exportFull()
        val text = service.encode(file)

        assertThat(file.pantrySpaceConfigs).hasSize(2)
        val fridge = file.pantrySpaceConfigs.first { it.storageType == PantryStorageType.FRIDGE.name }
        assertThat(fridge.status).isEqualTo(PantrySpaceStatus.PLENTY.name)
        assertThat(fridge.softItemCap).isEqualTo(6)
        assertThat(fridge.capacityNote).isEqualTo("两层搁架")
        val advice = requireNotNull(file.adviceAutoGenerate)
        assertThat(advice.autoGenerateEnabled).isTrue()
        assertThat(advice.dailyHour).isEqualTo(21)
        assertThat(advice.dailyMinute).isEqualTo(30)
        assertThat(advice.notifyEnabled).isFalse()
        // 非默认时刻 21:30 必须真正落进备份 JSON，而不是被默认值顶替。
        assertThat(text).contains("\"dailyHour\": 21")
        assertThat(text).contains("\"dailyMinute\": 30")

        val targetDb = newInMemoryDb()
        val targetPrefs = InMemoryPersonalPreferencesBackupStore()
        val targetService = BackupService(
            targetDb,
            clock,
            MerchantRepository(targetDb, clock),
            preferences = targetPrefs,
        )
        targetService.importFull(
            targetService.decode(text),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snapshots-prefs")),
        )

        val restoredSpace = targetPrefs.readSpaceConfigs().associateBy { it.storageType }
        val restoredFridge = requireNotNull(restoredSpace[PantryStorageType.FRIDGE.name])
        assertThat(restoredFridge.status).isEqualTo(PantrySpaceStatus.PLENTY.name)
        assertThat(restoredFridge.softItemCap).isEqualTo(6)
        assertThat(restoredFridge.capacityNote).isEqualTo("两层搁架")
        val restoredFreezer = requireNotNull(restoredSpace[PantryStorageType.FREEZER.name])
        assertThat(restoredFreezer.status).isEqualTo(PantrySpaceStatus.FULL.name)
        assertThat(restoredFreezer.softItemCap).isNull()
        assertThat(restoredFreezer.capacityNote).isNull()
        assertThat(targetPrefs.readAdviceAutoGenerate()).isEqualTo(
            AdviceAutoGenerateDto(autoGenerateEnabled = true, dailyHour = 21, dailyMinute = 30, notifyEnabled = false)
        )
        targetDb.close()
    }

    @Test
    fun importFull_legacyBackupWithoutSpaceAndAdviceFallsBackToDefaults() = runTest {
        // 一份真实的旧版全量备份 JSON：不含空间配置与自动生成偏好字段。
        val legacy = """
            {
              "schemaVersion": 1,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000,
              "merchants": [
                {"id": "m-legacy-prefs", "name": "旧版小店", "aliases": [], "supplyMode": "DELIVERY"}
              ]
            }
        """.trimIndent()

        val file = service.decode(legacy)
        assertThat(file.pantrySpaceConfigs).isEmpty()
        assertThat(file.adviceAutoGenerate).isNull()

        service.importFull(file, FullImportMode.MERGE, store)

        val afterSpace = prefsStore.readSpaceConfigs()
        assertThat(afterSpace).isEmpty()
        val afterAdvice = prefsStore.readAdviceAutoGenerate()
        assertThat(afterAdvice.autoGenerateEnabled).isFalse()
        assertThat(afterAdvice.dailyHour).isEqualTo(20)
        assertThat(afterAdvice.dailyMinute).isEqualTo(0)
        assertThat(afterAdvice.notifyEnabled).isTrue()
    }

    @Test
    fun importFull_legacyBackupResetsNonDefaultLocalPrefsToDefaults() = runTest {
        // 本机已有非默认空间配置与自动生成偏好；旧备份缺字段时必须回退出厂默认，而非保留本机值。
        prefsStore.writeSpaceConfigs(
            listOf(
                PantrySpaceConfigDto(
                    storageType = PantryStorageType.FRIDGE.name,
                    status = PantrySpaceStatus.UNAVAILABLE.name,
                    softItemCap = 2,
                    capacityNote = "不囤冷食",
                ),
            ),
        )
        prefsStore.writeAdviceAutoGenerate(
            AdviceAutoGenerateDto(
                autoGenerateEnabled = true,
                dailyHour = 18,
                dailyMinute = 30,
                notifyEnabled = false,
            ),
        )

        val legacy = """
            {
              "schemaVersion": 1,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000,
              "merchants": [
                {"id": "m-legacy-prefs", "name": "旧版小店", "aliases": [], "supplyMode": "DELIVERY"}
              ]
            }
        """.trimIndent()
        val file = service.decode(legacy)

        service.importFull(file, FullImportMode.RESTORE, store)

        val afterSpace = prefsStore.readSpaceConfigs()
        assertThat(afterSpace).isEmpty()
        val afterAdvice = prefsStore.readAdviceAutoGenerate()
        assertThat(afterAdvice.autoGenerateEnabled).isFalse()
        assertThat(afterAdvice.dailyHour).isEqualTo(20)
        assertThat(afterAdvice.dailyMinute).isEqualTo(0)
        assertThat(afterAdvice.notifyEnabled).isTrue()
    }

    @Test
    fun importFull_legacyBackupWithOnlyAutoGenerateEnabled_fallsBackToDefaultTime() = runTest {
        // 本机已是自定义 21:30；旧备份只写了总开关、缺时刻字段。
        // 解析不得崩溃，时刻按出厂默认 20:00 回落，而不是保留本机 21:30。
        prefsStore.writeAdviceAutoGenerate(
            AdviceAutoGenerateDto(
                autoGenerateEnabled = true,
                dailyHour = 21,
                dailyMinute = 30,
                notifyEnabled = false,
            )
        )
        val legacy = """
            {
              "schemaVersion": 1,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000,
              "adviceAutoGenerate": {
                "autoGenerateEnabled": true
              }
            }
        """.trimIndent()

        val file = service.decode(legacy)
        service.importFull(file, FullImportMode.MERGE, store)

        val after = prefsStore.readAdviceAutoGenerate()
        assertThat(after.autoGenerateEnabled).isTrue()
        assertThat(after.dailyHour).isEqualTo(DEFAULT_ADVICE_DAILY_HOUR)
        assertThat(after.dailyMinute).isEqualTo(DEFAULT_ADVICE_DAILY_MINUTE)
        assertThat(after.notifyEnabled).isTrue()
    }

    // ---------------------------------------------------------------------
    // 验收：无商家私人来源囤货条目随全量备份往返，模板整段剥离（含私人来源条目）
    // ---------------------------------------------------------------------

    @Test
    fun fullBackupRoundTripsPrivateSourcePantryWithSourceLabel() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "超市货架",
                supplyMode = SupplyMode.RETAIL_BRAND,
                channels = emptyList(),
            ),
        )
        pantry.upsert(
            PantryItemDraft(
                merchantId = merchant.merchant.id,
                itemName = "辛拉面",
                quantity = 3,
                unit = "包",
                storageType = PantryStorageType.FRIDGE,
                referencePriceCents = 1500,
                note = "临期优先吃",
            ),
        )
        pantry.upsert(
            PantryItemDraft(
                merchantId = null,
                itemName = "家人寄的腊肠",
                quantity = 2,
                unit = "根",
                storageType = PantryStorageType.FREEZER,
                sourceLabel = "家人寄来",
            ),
        )

        val file = service.exportFull()
        assertThat(file.pantryItems).hasSize(2)
        val privateItem = file.pantryItems.first { it.merchantId == null }
        assertThat(privateItem.sourceLabel).isEqualTo("家人寄来")

        val text = service.encode(file)
        assertThat(text).contains("家人寄的腊肠")
        assertThat(text).contains("家人寄来")

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        targetService.importFull(
            targetService.decode(text),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snapshots-private-pantry")),
        )

        val rows = targetDb.pantryItemDao().getAll()
        assertThat(rows).hasSize(2)
        val restoredPrivate = rows.first { it.merchantId == null }
        assertThat(restoredPrivate.itemName).isEqualTo("家人寄的腊肠")
        assertThat(restoredPrivate.sourceLabel).isEqualTo("家人寄来")
        val restoredBound = rows.first { it.merchantId != null }
        assertThat(restoredBound.itemName).isEqualTo("辛拉面")
        targetDb.close()
    }

    @Test
    fun exportTemplate_stripsSpaceConfigsAdviceAndAllPantryIncludingPrivateSource() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "同校商超",
                supplyMode = SupplyMode.RETAIL_BRAND,
                channels = emptyList(),
            ),
        )
        pantry.upsert(
            PantryItemDraft(
                merchantId = merchant.merchant.id,
                itemName = "辛拉面",
                quantity = 3,
                unit = "包",
                storageType = PantryStorageType.FRIDGE,
                note = "临期优先吃",
            ),
        )
        pantry.upsert(
            PantryItemDraft(
                merchantId = null,
                itemName = "家人寄的腊肠",
                quantity = 2,
                unit = "根",
                storageType = PantryStorageType.FREEZER,
                sourceLabel = "家人寄来",
            ),
        )
        prefsStore.writeSpaceConfigs(
            listOf(
                PantrySpaceConfigDto(
                    storageType = PantryStorageType.FRIDGE.name,
                    status = PantrySpaceStatus.GETTING_FULL.name,
                    softItemCap = 5,
                    capacityNote = "两层",
                ),
            )
        )
        prefsStore.writeAdviceAutoGenerate(AdviceAutoGenerateDto(true, 21, 30, true))

        val file = service.exportTemplate()
        val text = service.encode(file)

        // 白名单式证明：模板导出不含任何囤货条目节点（含无商家私人来源条目）
        assertThat(file.pantryItems).isEmpty()
        assertThat(text).doesNotContain("pantryItems")
        assertThat(text).doesNotContain("辛拉面")
        assertThat(text).doesNotContain("家人寄的腊肠")
        assertThat(text).doesNotContain("家人寄来")
        assertThat(text).doesNotContain("sourceLabel")
        // 不含三温区空间配置
        assertThat(file.pantrySpaceConfigs).isEmpty()
        assertThat(text).doesNotContain("pantrySpaceConfigs")
        assertThat(text).doesNotContain("softItemCap")
        assertThat(text).doesNotContain("capacityNote")
        assertThat(text).doesNotContain("两层")
        // 不含 AI 采购建议自动生成偏好
        assertThat(file.adviceAutoGenerate).isNull()
        assertThat(text).doesNotContain("adviceAutoGenerate")
        assertThat(text).doesNotContain("autoGenerateEnabled")
        assertThat(text).doesNotContain("advice_daily_hour")
        assertThat(text).doesNotContain("advice_daily_minute")
    }


    @Test
    fun fullBackupRoundTripsWatchSourceSignalCreatesActivityFlag() = runTest {
        // 来源级「信号即开团」开关必须随全量备份往返：导出 1、恢复后仍为 1；缺字段的旧备份按 0（关）。
        merchants.createMerchant(
            MerchantDraft(
                id = "m-sig",
                name = "面包铺",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = emptyList(),
            ),
        )
        val on = watchSources.save(
            merchantId = "m-sig",
            sourceName = "开团信号群",
            sourceType = WatchSourceType.GROUP_CHAT,
            keywordList = StoredKeywordList(),
        )
        watchSources.setSignalCreatesActivity(on.id, true)
        val off = watchSources.save(
            merchantId = "m-sig",
            sourceName = "普通群",
            sourceType = WatchSourceType.GROUP_CHAT,
            keywordList = StoredKeywordList(),
        )

        val file = service.exportFull()
        // #236：原信号即开团开关已统一并入「收到即触发」；显式设关后切回按条件触发。
        assertThat(file.watchSources.first { it.id == on.id }.triggerMode).isEqualTo(TriggerMode.ANY_NOTIFICATION.name)
        assertThat(file.watchSources.first { it.id == off.id }.triggerMode).isEqualTo(TriggerMode.ANY_NOTIFICATION.name)

        val text = service.encode(file)
        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        targetService.importFull(
            targetService.decode(text),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snapshots-signal")),
        )

        assertThat(targetDb.watchSourceDao().get(on.id)?.triggerMode).isEqualTo(TriggerMode.ANY_NOTIFICATION)
        assertThat(targetDb.watchSourceDao().get(off.id)?.triggerMode).isEqualTo(TriggerMode.ANY_NOTIFICATION)
        targetDb.close()
    }

    @Test
    fun fullBackupRoundTripsWatchSourcesWithSupportedPoints() = runTest {
        merchants.createMerchant(
            MerchantDraft(
                id = "m-ws",
                name = "团餐小馆",
                supplyMode = SupplyMode.DELIVERY,
                channels = emptyList(),
            ),
        )
        val pointA = pickup.upsert(PickupPointDraft(id = "pp-a", name = "三饭"))
        val pointB = pickup.upsert(PickupPointDraft(id = "pp-b", name = "南门"))

        val bound = watchSources.save(
            merchantId = "m-ws",
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            keywordList = StoredKeywordList(block = listOf("广告")),
            pickupPointIds = listOf(pointA.id, pointB.id),
        )
        watchSources.save(
            merchantId = "m-ws",
            sourceName = "晚团群",
            sourceType = WatchSourceType.MERCHANT_DM,
            keywordList = StoredKeywordList(),
            pickupPointIds = emptyList(),
        )

        val file = service.exportFull()
        assertThat(file.watchSources).hasSize(2)
        val boundDto = file.watchSources.first { it.id == bound.id }
        assertThat(boundDto.supportedPickupPointIds).containsExactly(pointA.id, pointB.id)
        assertThat(boundDto.keywordList.block).containsExactly("广告")
        val emptyDto = file.watchSources.first { it.sourceName == "晚团群" }
        assertThat(emptyDto.supportedPickupPointIds).isEmpty()
        assertThat(emptyDto.keywordList.totalCount()).isEqualTo(0)

        val text = service.encode(file)
        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        targetService.importFull(
            targetService.decode(text),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snapshots-watch")),
        )

        assertThat(targetDb.watchSourceDao().get(bound.id)?.sourceName).isEqualTo("午团群")
        assertThat(targetDb.watchSourceDao().get(bound.id)?.keywordList?.block).containsExactly("广告")
        assertThat(targetDb.sourcePickupPointDao().listPointIdsForSource(bound.id))
            .containsExactly(pointA.id, pointB.id)
        val restoredEmpty = targetDb.watchSourceDao().getAll().first { it.sourceName == "晚团群" }
        assertThat(targetDb.sourcePickupPointDao().listPointIdsForSource(restoredEmpty.id)).isEmpty()
        targetDb.close()
    }

    @Test
    fun fullBackupRoundTripsWatchSourceTriggerAndParseConfig() = runTest {
        // AC7：触发方式、解析方式、屏蔽词与默认常用取餐点随全量备份往返，恢复后与导出时一致。
        merchants.createMerchant(
            MerchantDraft(
                id = "m-trig",
                name = "团餐小馆",
                supplyMode = SupplyMode.DELIVERY,
                channels = emptyList(),
            ),
        )
        val pointX = pickup.upsert(PickupPointDraft(id = "pp-x", name = "三饭"))
        val configured = watchSources.save(
            merchantId = "m-trig",
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            keywordList = StoredKeywordList(block = listOf("广告")),
            pickupPointIds = listOf(pointX.id),
            triggerMode = TriggerMode.CONDITIONAL,
            triggerAtAll = true,
            triggerSenders = listOf("客服小王"),
            triggerAttachments = listOf(TriggerAttachmentKind.MINI_PROGRAM, TriggerAttachmentKind.IMAGE),
            triggerKeywords = listOf("接龙"),
            parseMode = ParseMode.AI_HOSTED,
        )
        val plain = watchSources.save(
            merchantId = "m-trig",
            sourceName = "晚团群",
            sourceType = WatchSourceType.MERCHANT_DM,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.LOCAL_ONLY,
        )

        val file = service.exportFull()
        val configuredDto = file.watchSources.first { it.id == configured.id }
        assertThat(configuredDto.triggerMode).isEqualTo("CONDITIONAL")
        assertThat(configuredDto.triggerAtAll).isTrue()
        assertThat(configuredDto.triggerSenders).containsExactly("客服小王")
        assertThat(configuredDto.triggerAttachments)
            .containsExactly(TriggerAttachmentKind.MINI_PROGRAM.name, TriggerAttachmentKind.IMAGE.name)
        assertThat(configuredDto.triggerKeywords).containsExactly("接龙")
        assertThat(configuredDto.parseMode).isEqualTo("AI_HOSTED")
        assertThat(configuredDto.keywordList.block).containsExactly("广告")
        assertThat(configuredDto.supportedPickupPointIds).containsExactly(pointX.id)
        val plainDto = file.watchSources.first { it.id == plain.id }
        assertThat(plainDto.triggerMode).isEqualTo("ANY_NOTIFICATION")
        assertThat(plainDto.parseMode).isEqualTo("LOCAL_ONLY")

        val text = service.encode(file)
        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        targetService.importFull(
            targetService.decode(text),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snapshots-trigger")),
        )

        val restored = WatchSourceRepository(targetDb, clock).observeAll().first()
            .first { it.id == configured.id }
        assertThat(restored.triggerMode).isEqualTo(TriggerMode.CONDITIONAL)
        assertThat(restored.triggerAtAll).isTrue()
        assertThat(restored.triggerSenders).containsExactly("客服小王")
        assertThat(restored.triggerAttachments)
            .containsExactly(TriggerAttachmentKind.MINI_PROGRAM, TriggerAttachmentKind.IMAGE)
        assertThat(restored.triggerKeywords).containsExactly("接龙")
        assertThat(restored.parseMode).isEqualTo(ParseMode.AI_HOSTED)
        assertThat(restored.keywordList.block).containsExactly("广告")
        assertThat(targetDb.sourcePickupPointDao().listPointIdsForSource(configured.id))
            .containsExactly(pointX.id)
        val restoredPlain = WatchSourceRepository(targetDb, clock).observeAll().first()
            .first { it.id == plain.id }
        assertThat(restoredPlain.triggerMode).isEqualTo(TriggerMode.ANY_NOTIFICATION)
        assertThat(restoredPlain.parseMode).isEqualTo(ParseMode.LOCAL_ONLY)
        targetDb.close()
    }

    @Test
    fun legacyWatchSourceDtoWithoutTriggerFields_defaultsToConditionalLocal() = runTest {
        // 旧备份缺触发 / 解析字段：回退「按条件触发 + 纯本地」，条件列表为空，零外发。
        val file = BackupFile(
            schemaVersion = BACKUP_SCHEMA_VERSION,
            mode = BackupMode.FULL,
            exportedAtEpochMillis = 1_760_000_000_000L,
            merchants = listOf(
                MerchantDto(
                    id = "m-legacy",
                    name = "旧店",
                    aliases = emptyList(),
                    supplyMode = SupplyMode.ONLINE_BAKERY.code,
                    stance = null,
                ),
            ),
            watchSources = listOf(
                WatchSourceDto(
                    id = "ws-legacy",
                    merchantId = "m-legacy",
                    sourceName = "旧福利群",
                    sourceType = WatchSourceType.GROUP_CHAT.name,
                    enabled = true,
                    createdAtEpochMillis = 1,
                ),
            ),
        )

        service.importFull(file, FullImportMode.RESTORE, store)

        val restored = WatchSourceRepository(database, clock).observeAll().first().single()
        assertThat(restored.triggerMode).isEqualTo(TriggerMode.CONDITIONAL)
        assertThat(restored.triggerAtAll).isFalse()
        assertThat(restored.triggerSenders).isEmpty()
        assertThat(restored.triggerAttachments).isEmpty()
        assertThat(restored.triggerKeywords).isEmpty()
        assertThat(restored.parseMode).isEqualTo(ParseMode.LOCAL_ONLY)
    }

    @Test
    fun exportTemplate_stripsWatchSources() = runTest {
        merchants.createMerchant(
            MerchantDraft(
                id = "m-ws",
                name = "团餐小馆",
                supplyMode = SupplyMode.DELIVERY,
                channels = emptyList(),
            ),
        )
        watchSources.save(
            merchantId = "m-ws",
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            keywordList = StoredKeywordList(),
            pickupPointIds = emptyList(),
        )

        val file = service.exportTemplate()
        val text = service.encode(file)
        assertThat(file.watchSources).isEmpty()
        assertThat(text).doesNotContain("午团群")
    }

    @Test
    fun decodeLegacyBackupWithoutWatchSources_defaultsEmptyAndImportsSafely() = runTest {
        val legacy = """
            {
              "schemaVersion": 1,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000,
              "merchants": [
                {"id": "m-legacy-watch", "name": "旧版小店", "aliases": [], "supplyMode": "DELIVERY"}
              ]
            }
        """.trimIndent()

        val file = service.decode(legacy)
        assertThat(file.watchSources).isEmpty()

        service.importFull(file, FullImportMode.MERGE, store)
        assertThat(watchSources.observeAll().first()).isEmpty()
        assertThat(requireNotNull(merchants.observeMerchant("m-legacy-watch").first())).isNotNull()
    }

    // ---------------------------------------------------------------------
    // 验收：活动时间来源 / 取餐点原文、订单取餐点原文随全量备份往返
    // ---------------------------------------------------------------------

    @Test
    fun fullBackupRoundTripsActivityTimeSourceRawAndOrderRaw_restorePath() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(name = "吐司店", supplyMode = SupplyMode.ONLINE_BAKERY, channels = emptyList()),
        )
        val manualActivity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "人工团",
                timeSource = TimeSource.MANUAL,
                pickupPointRaw = null,
            ),
        )
        GroupBuyOrderRepository(database, clock).upsert(
            GroupBuyOrderDraft(
                activityId = manualActivity.id,
                items = listOf(GroupBuyOrderItem("吐司", 1, 800)),
                pickupPointRaw = null,
            ),
        )
        val aiActivity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "AI 识别团",
                timeSource = TimeSource.AI,
                pickupPointRaw = "七饭天台",
            ),
        )
        GroupBuyOrderRepository(database, clock).upsert(
            GroupBuyOrderDraft(
                activityId = aiActivity.id,
                items = listOf(GroupBuyOrderItem("贝果", 2, 1200)),
                pickupPointRaw = "三饭侧门",
            ),
        )

        val file = service.exportFull()
        val bySummary = file.groupBuyActivities.associateBy { it.summary }
        assertThat(bySummary["人工团"]!!.timeSource).isEqualTo("MANUAL")
        assertThat(bySummary["人工团"]!!.pickupPointRaw).isNull()
        assertThat(bySummary["AI 识别团"]!!.timeSource).isEqualTo("AI")
        assertThat(bySummary["AI 识别团"]!!.pickupPointRaw).isEqualTo("七饭天台")
        val rawOrderDtos = file.groupBuyOrders.map { it.pickupPointRaw }
        assertThat(rawOrderDtos).containsExactly(null, "三饭侧门")

        val text = service.encode(file)
        assertThat(text).contains("\"timeSource\": \"AI\"")
        assertThat(text).contains("七饭天台")
        assertThat(text).contains("三饭侧门")

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        targetService.importFull(
            targetService.decode(text),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snap-raw-restore")),
        )

        val restoredActivities = GroupBuyRepository(targetDb, clock).observeActivities().first()
        val restoredManual = restoredActivities.first { it.summary == "人工团" }
        val restoredAi = restoredActivities.first { it.summary == "AI 识别团" }
        assertThat(restoredManual.timeSource).isEqualTo(TimeSource.MANUAL)
        assertThat(restoredManual.pickupPointRaw).isNull()
        assertThat(restoredAi.timeSource).isEqualTo(TimeSource.AI)
        assertThat(restoredAi.pickupPointRaw).isEqualTo("七饭天台")
        val restoredOrders = GroupBuyOrderRepository(targetDb, clock).observeOrders().first()
        assertThat(restoredOrders.map { it.pickupPointRaw }).containsExactly(null, "三饭侧门")
        targetDb.close()
    }

    @Test
    fun fullBackupRoundTripsTimeSourceAndRaw_mergePath() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(name = "吐司店", supplyMode = SupplyMode.ONLINE_BAKERY, channels = emptyList()),
        )
        val activity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "规则命中团",
                timeSource = TimeSource.LOCAL_RULE,
                pickupPointRaw = "南门驿站",
            ),
        )
        GroupBuyOrderRepository(database, clock).upsert(
            GroupBuyOrderDraft(
                activityId = activity.id,
                items = listOf(GroupBuyOrderItem("吐司", 1, 800)),
                pickupPointRaw = "南门驿站",
            ),
        )

        val backup = service.encode(service.exportFull())

        val targetDb = newInMemoryDb()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        targetService.importFull(
            targetService.decode(backup),
            FullImportMode.MERGE,
            DirectoryBackupFileStore(File(tempFolder.root, "snap-raw-merge")),
        )

        val restoredActivity = GroupBuyRepository(targetDb, clock).observeActivities().first().single()
        assertThat(restoredActivity.timeSource).isEqualTo(TimeSource.LOCAL_RULE)
        assertThat(restoredActivity.pickupPointRaw).isEqualTo("南门驿站")
        val restoredOrder = GroupBuyOrderRepository(targetDb, clock).observeOrders().first().single()
        assertThat(restoredOrder.pickupPointRaw).isEqualTo("南门驿站")
        targetDb.close()
    }

    @Test
    fun legacyBackupWithoutTimeSourceAndRaw_fallsBackToManualAndNull() = runTest {
        val legacy = """
            {
              "schemaVersion": 1,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000,
              "merchants": [
                {"id": "m-legacy-ts", "name": "旧版小店", "aliases": [], "supplyMode": "DELIVERY"}
              ],
              "groupBuyActivities": [
                {
                  "id": "a-legacy",
                  "merchantId": "m-legacy-ts",
                  "summary": "旧团",
                  "isClosed": false,
                  "disposition": "PENDING",
                  "createdAtEpochMillis": 1,
                  "updatedAtEpochMillis": 1
                }
              ],
              "groupBuyOrders": [
                {
                  "id": "o-legacy",
                  "activityId": "a-legacy",
                  "createdAtEpochMillis": 1,
                  "updatedAtEpochMillis": 1
                }
              ]
            }
        """.trimIndent()

        service.importFull(service.decode(legacy), FullImportMode.MERGE, store)

        val restoredActivity = GroupBuyRepository(database, clock).observeActivities().first().single()
        assertThat(restoredActivity.timeSource).isEqualTo(TimeSource.MANUAL)
        assertThat(restoredActivity.pickupPointRaw).isNull()
        val restoredOrder = GroupBuyOrderRepository(database, clock).observeOrders().first().single()
        assertThat(restoredOrder.pickupPointRaw).isNull()
    }

    @Test
    fun legacyBackupWithIllegalTimeSourceName_fallsBackToManual() = runTest {
        val legacy = BackupFile(
            schemaVersion = 1,
            mode = BackupMode.FULL,
            exportedAtEpochMillis = 1_760_000_000_000L,
            merchants = listOf(
                MerchantDto(
                    id = "m-bad-ts",
                    name = "旧版小店",
                    aliases = emptyList(),
                    supplyMode = SupplyMode.DELIVERY.code,
                ),
            ),
            groupBuyActivities = listOf(
                GroupBuyActivityDto(
                    id = "a-bad-ts",
                    merchantId = "m-bad-ts",
                    summary = "非法来源团",
                    isClosed = false,
                    disposition = GroupBuyDisposition.PENDING.name,
                    timeSource = "NOT_A_VALID_SOURCE",
                    createdAtEpochMillis = 1,
                    updatedAtEpochMillis = 1,
                ),
            ),
        )

        service.importFull(legacy, FullImportMode.MERGE, store)

        val restored = GroupBuyRepository(database, clock).observeActivities().first().single()
        assertThat(restored.timeSource).isEqualTo(TimeSource.MANUAL)
    }

    @Test
    fun pickupPointRawEmptyOrBlank_normalizesToNullOnImport() = runTest {
        val legacy = BackupFile(
            schemaVersion = BACKUP_SCHEMA_VERSION,
            mode = BackupMode.FULL,
            exportedAtEpochMillis = 1_760_000_000_000L,
            merchants = listOf(
                MerchantDto(
                    id = "m-raw-blank",
                    name = "空原文店",
                    aliases = emptyList(),
                    supplyMode = SupplyMode.DELIVERY.code,
                ),
            ),
            groupBuyActivities = listOf(
                GroupBuyActivityDto(
                    id = "a-raw-empty",
                    merchantId = "m-raw-blank",
                    summary = "空原文活动",
                    isClosed = false,
                    disposition = GroupBuyDisposition.PENDING.name,
                    pickupPointRaw = "",
                    createdAtEpochMillis = 1,
                    updatedAtEpochMillis = 1,
                ),
                GroupBuyActivityDto(
                    id = "a-raw-blank",
                    merchantId = "m-raw-blank",
                    summary = "空白原文活动",
                    isClosed = false,
                    disposition = GroupBuyDisposition.PENDING.name,
                    pickupPointRaw = "   ",
                    createdAtEpochMillis = 2,
                    updatedAtEpochMillis = 2,
                ),
            ),
            groupBuyOrders = listOf(
                GroupBuyOrderDto(
                    id = "o-raw-empty",
                    activityId = "a-raw-empty",
                    pickupPointRaw = "",
                    createdAtEpochMillis = 1,
                    updatedAtEpochMillis = 1,
                ),
                GroupBuyOrderDto(
                    id = "o-raw-blank",
                    activityId = "a-raw-blank",
                    pickupPointRaw = "  ",
                    createdAtEpochMillis = 2,
                    updatedAtEpochMillis = 2,
                ),
            ),
        )

        service.importFull(legacy, FullImportMode.MERGE, store)

        val restoredActivities = GroupBuyRepository(database, clock).observeActivities().first()
        assertThat(restoredActivities.all { it.pickupPointRaw == null }).isTrue()
        val restoredOrders = GroupBuyOrderRepository(database, clock).observeOrders().first()
        assertThat(restoredOrders.all { it.pickupPointRaw == null }).isTrue()
    }

    // ---------------------------------------------------------------------
    // 验收：备份版本门禁（接受 1 / 2，超版本明确拒绝并给可读原因）
    // ---------------------------------------------------------------------

    @Test
    fun importFull_rejectsFutureSchemaVersionWithReadableReason() = runTest {
        val future = BackupFile(
            schemaVersion = BACKUP_SCHEMA_VERSION + 1,
            mode = BackupMode.FULL,
            exportedAtEpochMillis = 1_760_000_000_000L,
        )

        val error = assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { service.importFull(future, FullImportMode.MERGE, store) }
        }
        // 错误信息必须带当前支持版本，便于用户判断是否需要升级应用。
        assertThat(error.message).contains(BACKUP_SCHEMA_VERSION.toString())
        assertThat(error.message).contains("备份")

        // 拒绝发生在写回滚快照与改库之前：本机快照目录保持为空。
        assertThat(store.listSnapshots()).isEmpty()
    }

    @Test
    fun importLegacySchemaVersion1_acceptedAndRestoresSafely() = runTest {
        val legacy = BackupFile(
            schemaVersion = 1,
            mode = BackupMode.FULL,
            exportedAtEpochMillis = 1_760_000_000_000L,
            merchants = listOf(
                MerchantDto(
                    id = "m-v1",
                    name = "v1 旧版店",
                    aliases = emptyList(),
                    supplyMode = SupplyMode.DELIVERY.code,
                ),
            ),
        )

        service.importFull(legacy, FullImportMode.MERGE, store)

        val profile = requireNotNull(merchants.observeMerchant("m-v1").first())
        assertThat(profile.merchant.name).isEqualTo("v1 旧版店")
    }

    // ---------------------------------------------------------------------
    // 验收：同校模板剥离私人取餐点、来源关联与时间来源 / 取餐点原文
    // ---------------------------------------------------------------------

    @Test
    fun exportTemplate_stripsTimeSourceRawAndSourcePickupLinks() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                id = "m-tpl",
                name = "同校团餐",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        pickup.upsert(PickupPointDraft(id = "pp-tpl", name = "宿舍", aliases = listOf("宿舍楼下")))
        val source = watchSources.save(
            merchantId = "m-tpl",
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = listOf("pp-tpl"),
        )
        watchSources.setLastPickupPointId(source.id, "pp-tpl")
        val activity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = "m-tpl",
                summary = "模板团",
                timeSource = TimeSource.AI,
                pickupPointId = "pp-tpl",
                pickupPointRaw = "宿舍楼下",
            ),
        )
        GroupBuyOrderRepository(database, clock).upsert(
            GroupBuyOrderDraft(
                activityId = activity.id,
                items = listOf(GroupBuyOrderItem("吐司", 1, 800)),
                pickupPointRaw = "宿舍楼下",
            ),
        )

        val file = service.exportTemplate()
        val text = service.encode(file)

        assertThat(file.pickupPoints).isEmpty()
        assertThat(file.watchSources).isEmpty()
        assertThat(file.groupBuyActivities).isEmpty()
        assertThat(file.groupBuyOrders).isEmpty()
        assertThat(text).doesNotContain("宿舍")
        assertThat(text).doesNotContain("timeSource")
        assertThat(text).doesNotContain("pickupPointRaw")
        assertThat(text).doesNotContain("supportedPickupPointIds")
        assertThat(text).doesNotContain("lastPickupPointId")

        // 个人全量备份必须保留这些私人痕迹与字段名。
        val fullText = service.encode(service.exportFull())
        assertThat(fullText).contains("timeSource")
        assertThat(fullText).contains("pickupPointRaw")
        assertThat(fullText).contains("宿舍楼下")
    }

    // ---------------------------------------------------------------------
    // 验收：导入时悬空取餐点引用（活动 / 订单 / 来源记忆）按有效点集合过滤为 null
    // ---------------------------------------------------------------------

    @Test
    fun importFull_danglingPickupPointIdsAndLastMemory_areFilteredToNull() = runTest {
        val file = BackupFile(
            schemaVersion = BACKUP_SCHEMA_VERSION,
            mode = BackupMode.FULL,
            exportedAtEpochMillis = 1_760_000_000_000L,
            merchants = listOf(
                MerchantDto(
                    id = "m-dangle",
                    name = "悬空店",
                    aliases = emptyList(),
                    supplyMode = SupplyMode.DELIVERY.code,
                ),
            ),
            watchSources = listOf(
                WatchSourceDto(
                    id = "ws-dangle",
                    merchantId = "m-dangle",
                    sourceName = "悬空群",
                    sourceType = WatchSourceType.GROUP_CHAT.name,
                    enabled = true,
                    supportedPickupPointIds = listOf("pp-missing"),
                    lastPickupPointId = "pp-missing",
                    createdAtEpochMillis = 1,
                ),
            ),
            groupBuyActivities = listOf(
                GroupBuyActivityDto(
                    id = "a-dangle",
                    merchantId = "m-dangle",
                    summary = "悬空团",
                    isClosed = false,
                    disposition = GroupBuyDisposition.PENDING.name,
                    pickupPointId = "pp-missing",
                    createdAtEpochMillis = 1,
                    updatedAtEpochMillis = 1,
                ),
            ),
            groupBuyOrders = listOf(
                GroupBuyOrderDto(
                    id = "o-dangle",
                    activityId = "a-dangle",
                    pickupPointId = "pp-missing",
                    createdAtEpochMillis = 1,
                    updatedAtEpochMillis = 1,
                ),
            ),
        )

        service.importFull(file, FullImportMode.RESTORE, store)

        val restoredActivity = GroupBuyRepository(database, clock).observeActivities().first().single()
        assertThat(restoredActivity.pickupPointId).isNull()
        val restoredOrder = GroupBuyOrderRepository(database, clock).observeOrders().first().single()
        assertThat(restoredOrder.pickupPointId).isNull()
        val restoredSource = WatchSourceRepository(database, clock).observeAll().first().single()
        assertThat(restoredSource.lastPickupPointId).isNull()
        assertThat(database.sourcePickupPointDao().listPointIdsForSource("ws-dangle")).isEmpty()
    }

    // ---------------------------------------------------------------------
    // 验收：归档商家随全量备份往返后仍是归档状态，不会回到默认列表
    // ---------------------------------------------------------------------

    private suspend fun seedArchivedAndActiveMerchants() {
        merchants.createMerchant(
            MerchantDraft(id = "m-archived", name = "误建小店", supplyMode = SupplyMode.DELIVERY, channels = emptyList()),
        )
        merchants.createMerchant(
            MerchantDraft(id = "m-active", name = "常吃小店", supplyMode = SupplyMode.DELIVERY, channels = emptyList()),
        )
        merchants.setArchived("m-archived", archived = true)
    }

    @Test
    fun archivedMerchant_staysArchivedAfterFullRestoreRoundTrip() = runTest {
        seedArchivedAndActiveMerchants()
        val text = service.encode(service.exportFull())

        val targetDb = newInMemoryDb()
        val targetMerchants = MerchantRepository(targetDb, clock)
        val targetService = BackupService(targetDb, clock, targetMerchants)
        targetService.importFull(targetService.decode(text), FullImportMode.RESTORE, store)

        assertThat(targetMerchants.observeMerchants().first().map { it.merchant.name })
            .containsExactly("常吃小店")
        val all = targetMerchants.observeMerchants(MerchantFilter(includeArchived = true)).first()
        assertThat(all.associate { it.merchant.name to it.merchant.isArchived })
            .containsExactly("误建小店", true, "常吃小店", false)
        targetDb.close()
    }

    @Test
    fun scheduleAndOpenMarkRoundTripThroughFullBackup() = runTest {
        val created = merchants.createMerchant(
            MerchantDraft(
                id = "m-schedule",
                name = "临时出摊点",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                schedule = MerchantSchedule.TEMPORARY,
                channels = emptyList(),
            )
        )
        merchants.markOpenToday(created.merchant.id)
        val todayEpochDay = clock.today().toEpochDay().toInt()

        val text = service.encode(service.exportFull())
        val targetDb = newInMemoryDb()
        val targetMerchants = MerchantRepository(targetDb, clock)
        val targetService = BackupService(targetDb, clock, targetMerchants)
        targetService.importFull(targetService.decode(text), FullImportMode.RESTORE, store)

        val restored = targetMerchants.observeMerchant("m-schedule").first()!!
        assertThat(restored.merchant.schedule).isEqualTo(MerchantSchedule.TEMPORARY)
        assertThat(restored.merchant.openOnEpochDay).isEqualTo(todayEpochDay)
        targetDb.close()
    }

    @Test
    fun archivedMerchant_staysArchivedAfterMergeIntoEmptyDevice() = runTest {
        seedArchivedAndActiveMerchants()
        val text = service.encode(service.exportFull())

        val targetDb = newInMemoryDb()
        val targetMerchants = MerchantRepository(targetDb, clock)
        val targetService = BackupService(targetDb, clock, targetMerchants)
        targetService.importFull(targetService.decode(text), FullImportMode.MERGE, store)

        assertThat(targetMerchants.observeMerchants().first().map { it.merchant.name })
            .containsExactly("常吃小店")
        targetDb.close()
    }

    @Test
    fun exportTemplate_doesNotCarryPersonalArchiveFlag() = runTest {
        seedArchivedAndActiveMerchants()

        val text = service.encode(service.exportTemplate())

        // 同校清单模板面向他人分享，不携带本机个人归档标记：DTO 该字段省略（null 不写键），
        // 导入方按未归档处理；归档状态只随个人全量备份往返。
        assertThat(text).doesNotContain("isArchived")
    }

    // ---------------------------------------------------------------------
    // 验收：导出概览条数、增量合并跳过 / 冲突计数、快照列表与回滚往返
    // ---------------------------------------------------------------------

    @Test
    fun exportFull_buildsOverviewCounts() = runTest {
        seedSampleData()
        seedPantryAndTracked("merchant-shared-1")

        val file = service.exportFull()
        val summary = ExportSummary.from(file)

        assertThat(summary.merchants).isEqualTo(1)
        assertThat(summary.channels).isEqualTo(1)
        assertThat(summary.groups).isEqualTo(1)
        assertThat(summary.meals).isEqualTo(1)
        assertThat(summary.plans).isEqualTo(1)
        assertThat(summary.activities).isEqualTo(1)
        assertThat(summary.orders).isEqualTo(0)
        assertThat(summary.pickupPoints).isEqualTo(0)
        assertThat(summary.watchSources).isEqualTo(0)
    }

    @Test
    fun mergeFull_countsSkippedForExistingAndConflictsForMissingParent() = runTest {
        merchants.createMerchant(
            MerchantDraft(id = "m-shared", name = "同校甜品店", supplyMode = SupplyMode.DELIVERY, channels = emptyList()),
        )

        val file = BackupFile(
            schemaVersion = BACKUP_SCHEMA_VERSION,
            mode = BackupMode.FULL,
            exportedAtEpochMillis = 1_760_000_000_000L,
            merchants = listOf(
                MerchantDto(
                    id = "m-shared",
                    name = "同校甜品店",
                    aliases = emptyList(),
                    supplyMode = SupplyMode.DELIVERY.code,
                ),
            ),
            meals = listOf(
                MealDto(id = "meal-1", merchantId = "m-shared", itemNames = listOf("招牌菜A")),
                MealDto(id = "meal-2", merchantId = "m-ghost", itemNames = listOf("悬空餐")),
            ),
            groupBuyActivities = listOf(
                GroupBuyActivityDto(
                    id = "act-1",
                    merchantId = "m-ghost",
                    summary = "悬空团",
                    isClosed = false,
                    disposition = GroupBuyDisposition.PENDING.name,
                    createdAtEpochMillis = 1,
                    updatedAtEpochMillis = 1,
                ),
            ),
            watchSources = listOf(
                WatchSourceDto(
                    id = "ws-1",
                    merchantId = "m-ghost",
                    sourceName = "悬空群",
                    sourceType = WatchSourceType.GROUP_CHAT.name,
                    enabled = true,
                    createdAtEpochMillis = 1,
                ),
            ),
        )

        val summary = service.importFull(file, FullImportMode.MERGE, store)

        // 本机已存在的商家记为跳过；父商家缺失的用餐记录 / 活动 / 来源记为冲突并放弃，避免外键悬空。
        assertThat(summary.merchantsAdded).isEqualTo(0)
        assertThat(summary.skipped).isEqualTo(1)
        assertThat(summary.conflicts).isEqualTo(3)
        assertThat(summary.mealsAdded).isEqualTo(1)
        assertThat(summary.activitiesAdded).isEqualTo(0)
    }

    @Test
    fun listSnapshots_returnsLocalSnapshotNamesLatestLast() = runTest {
        seedSampleData()
        val backup = service.encode(service.exportFull())

        val summary = service.importFull(service.decode(backup), FullImportMode.RESTORE, store)

        val snapshots = service.listSnapshots(store)
        assertThat(snapshots).containsExactly(summary.snapshotName)
        assertThat(store.listSnapshots()).isEqualTo(snapshots)
    }

    @Test
    fun restoreSnapshot_roundtripsActivityOrderPickupPointSourceAndBookingKey() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(name = "吐司店", supplyMode = SupplyMode.CAMPUS_GROUP_MEAL, channels = emptyList()),
        )
        pickup.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        pickup.upsert(PickupPointDraft(id = "pp-2", name = "南门"))
        val source = watchSources.save(
            merchantId = merchant.merchant.id,
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = listOf("pp-1"),
        )
        watchSources.setLastPickupPointId(source.id, "pp-1")
        val activity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "周五团",
                pickupPointId = "pp-1",
                providedPickupPointIds = listOf("pp-1", "pp-2"),
                bookingKey = "link-1",
                timeSource = TimeSource.MANUAL,
                mealDateEpochDay = 20_000,
                mealSlot = CampusMealSlot.LUNCH,
            ),
        )
        GroupBuyOrderRepository(database, clock).upsert(
            GroupBuyOrderDraft(
                activityId = activity.id,
                items = listOf(GroupBuyOrderItem("吐司", 1, 800)),
                pickupPointId = "pp-2",
            ),
        )

        val snapshotText = service.encode(service.exportFull())
        val seedSnapshot = store.writeSnapshot("rollback-seed.json", snapshotText)

        // 回滚前库内再改动一份「当前状态」
        merchants.createMerchant(
            MerchantDraft(name = "回滚前新增店", supplyMode = SupplyMode.DELIVERY, channels = emptyList()),
        )

        val summary = service.restoreSnapshot(seedSnapshot, store)
        assertThat(summary.snapshotName).isNotNull()

        val restoredActivity = GroupBuyRepository(database, clock).observeActivities().first().single()
        val restoredOrder = GroupBuyOrderRepository(database, clock).observeOrders().first().single()
        val restoredSource = WatchSourceRepository(database, clock).observeAll().first().single()
        assertThat(restoredActivity.bookingKey).isEqualTo("link-1")
        assertThat(restoredActivity.timeSource).isEqualTo(TimeSource.MANUAL)
        assertThat(restoredActivity.providedPickupPointIds).containsExactly("pp-1", "pp-2")
        assertThat(restoredActivity.pickupPointId).isEqualTo("pp-1")
        assertThat(restoredOrder.pickupPointId).isEqualTo("pp-2")
        assertThat(restoredSource.lastPickupPointId).isEqualTo("pp-1")
        assertThat(database.sourcePickupPointDao().listPointIdsForSource(source.id)).containsExactly("pp-1")
        // 快照之后新增的店已被快照内容替换掉。
        assertThat(merchants.observeMerchants().first().map { it.merchant.name }).containsExactly("吐司店")
    }

    @Test
    fun restoreSnapshot_keepsExtraSafetySnapshotBeforeReplacingDatabase() = runTest {
        seedSampleData()
        val backupText = service.encode(service.exportFull())
        val seedSnapshot = store.writeSnapshot("rollback-seed.json", backupText)
        merchants.createMerchant(
            MerchantDraft(name = "回滚前新增店", supplyMode = SupplyMode.DELIVERY, channels = emptyList()),
        )

        assertThat(service.listSnapshots(store)).containsExactly(seedSnapshot)

        val summary = service.restoreSnapshot(seedSnapshot, store)

        // 回滚前自动再留一份当前状态快照：快照数 +1，且返回名是这份新退路快照。
        val after = service.listSnapshots(store)
        assertThat(after).hasSize(2)
        assertThat(summary.snapshotName).isNotNull()
        assertThat(summary.snapshotName).isNotEqualTo(seedSnapshot)
        assertThat(after).contains(seedSnapshot)
        assertThat(after).contains(summary.snapshotName)

        val safetyFile = service.decode(store.readSnapshot(summary.snapshotName!!)!!)
        assertThat(safetyFile.merchants.map { it.name }).contains("回滚前新增店")

        // 库内容已回到种子快照。
        assertThat(merchants.observeMerchants().first().map { it.merchant.name }).contains("同校甜品店")
    }

    @Test
    fun restoreSnapshot_abortsWithoutChangingDatabaseWhenSnapshotCorrupt() = runTest {
        seedSampleData()
        val corruptStore = object : BackupFileStore {
            override suspend fun writeSnapshot(name: String, content: String): String = name
            override suspend fun readSnapshot(name: String): String? = "{{not-json"
            override suspend fun listSnapshots(): List<String> = emptyList()
        }

        assertThrows(Exception::class.java) {
            kotlinx.coroutines.runBlocking {
                service.restoreSnapshot("rollback-seed.json", corruptStore)
            }
        }

        // 损坏快照解码失败：不留退路快照、不清库，本地数据原样保留。
        assertThat(database.merchantDao().getAllMerchants().map { it.name }).contains("同校甜品店")
    }

    @Test
    fun legacyBackupWithoutArchivedField_restoresAsUnarchivedWithoutCrash() = runTest {
        val legacy = BackupFile(
            schemaVersion = BACKUP_SCHEMA_MIN_SUPPORTED,
            mode = BackupMode.FULL,
            exportedAtEpochMillis = 1_760_000_000_000L,
            merchants = listOf(
                MerchantDto(
                    id = "m-old",
                    name = "旧版小店",
                    aliases = emptyList(),
                    supplyMode = SupplyMode.DELIVERY.code,
                ),
            ),
        )

        service.importFull(legacy, FullImportMode.MERGE, store)

        val profile = requireNotNull(merchants.observeMerchant("m-old").first())
        assertThat(profile.merchant.isArchived).isFalse()
    }

    // ---------------------------------------------------------------------
    // 验收：带图 .zip 归档导出/导入、缺失跳过、增量护图、无损回滚与规则合并
    // ---------------------------------------------------------------------

    @Test
    fun exportFullArchive_andImportFullArchive_roundTripsMealAndOrderPhotos() = runTest {
        val sourcePhotoDir = File(tempFolder.root, "source-photos").apply { mkdirs() }
        val targetPhotoDir = File(tempFolder.root, "target-photos").apply { mkdirs() }
        val sourcePhotoPort = DirectoryBackupPhotoStore(sourcePhotoDir)
        val targetPhotoPort = DirectoryBackupPhotoStore(targetPhotoDir)
        val archiveService = BackupService(
            database = database,
            clock = clock,
            merchants = merchants,
            profiles = profiles,
            keywords = keywordStore,
            preferences = prefsStore,
            photoPort = sourcePhotoPort,
        )

        val mealBytes = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val orderBytes = byteArrayOf(0x0A, 0x0B, 0x0C, 0x0D)
        val mealPhotoFile = File(sourcePhotoDir, "meal_1.jpg").apply { writeBytes(mealBytes) }
        val orderPhotoFile = File(sourcePhotoDir, "order_1.png").apply { writeBytes(orderBytes) }

        val merchant = merchants.createMerchant(
            MerchantDraft(
                id = "m-zip",
                name = "带图团购店",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = emptyList(),
            ),
        )
        val meal = meals.upsert(
            MealRecordDraft(
                merchantId = merchant.merchant.id,
                itemNames = listOf("黄油吐司"),
                photoPaths = listOf(mealPhotoFile.absolutePath),
            ),
        )
        val activity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                summary = "周末开团",
            ),
        )
        val order = GroupBuyOrderRepository(database, clock).upsert(
            GroupBuyOrderDraft(
                activityId = activity.id,
                items = listOf(GroupBuyOrderItem("黄油吐司", 1, 2400)),
                orderImagePaths = listOf(orderPhotoFile.absolutePath),
            ),
        )

        val exported = archiveService.exportFullArchive()
        assertThat(BackupArchiveCodec.isZip(exported.bytes)).isTrue()
        assertThat(exported.summary.images).isEqualTo(2)

        val decodedArchive = BackupArchiveCodec.decodeArchive(exported.bytes, archiveService::decode)
        assertThat(decodedArchive.file.meals.single().photoEntries)
            .containsExactly("photos/meals/${meal.id}_0.jpg")
        assertThat(decodedArchive.file.groupBuyOrders.single().orderImageEntries)
            .containsExactly("photos/orders/${order.id}_0.png")
        assertThat(decodedArchive.file.meals.single().localPhotoPaths).isNull()
        assertThat(decodedArchive.file.groupBuyOrders.single().localOrderImagePaths).isNull()

        val targetDb = newInMemoryDb()
        val targetService = BackupService(
            database = targetDb,
            clock = clock,
            merchants = MerchantRepository(targetDb, clock),
            photoPort = targetPhotoPort,
        )
        val targetSnapshotStore = DirectoryBackupFileStore(File(tempFolder.root, "zip-target-snapshots"))
        targetService.importFullArchive(exported.bytes, FullImportMode.RESTORE, targetSnapshotStore)

        val restoredMeal = MealRecordRepository(targetDb, clock).allRecords().single()
        assertThat(restoredMeal.photoPaths).hasSize(1)
        val restoredMealFile = File(restoredMeal.photoPaths.single())
        assertThat(restoredMealFile.isFile).isTrue()
        assertThat(restoredMealFile.parentFile!!.canonicalFile).isEqualTo(targetPhotoDir.canonicalFile)
        assertThat(restoredMealFile.readBytes()).isEqualTo(mealBytes)

        val restoredOrder = GroupBuyOrderRepository(targetDb, clock).getAllOrders().single()
        assertThat(restoredOrder.orderImagePaths).hasSize(1)
        val restoredOrderFile = File(restoredOrder.orderImagePaths.single())
        assertThat(restoredOrderFile.isFile).isTrue()
        assertThat(restoredOrderFile.parentFile!!.canonicalFile).isEqualTo(targetPhotoDir.canonicalFile)
        assertThat(restoredOrderFile.readBytes()).isEqualTo(orderBytes)
        targetDb.close()
    }

    @Test
    fun exportFullArchive_skipsMissingImagesAndImportSkipsMissingZipEntries() = runTest {
        val photoDir = File(tempFolder.root, "partial-photos").apply { mkdirs() }
        val photoPort = DirectoryBackupPhotoStore(photoDir)
        val archiveService = BackupService(database, clock, merchants, photoPort = photoPort)

        val existingBytes = byteArrayOf(0x11, 0x22, 0x33)
        val existingFile = File(photoDir, "present.jpg").apply { writeBytes(existingBytes) }
        val missingFile = File(photoDir, "gone.jpg")

        val merchant = merchants.createMerchant(
            MerchantDraft(id = "m-missing", name = "缺图测试店", supplyMode = SupplyMode.DELIVERY, channels = emptyList()),
        )
        val meal = meals.upsert(
            MealRecordDraft(
                merchantId = merchant.merchant.id,
                itemNames = listOf("煎饺"),
                photoPaths = listOf(existingFile.absolutePath, missingFile.absolutePath),
            ),
        )

        val exported = archiveService.exportFullArchive()
        assertThat(exported.summary.images).isEqualTo(1)
        val archive = BackupArchiveCodec.decodeArchive(exported.bytes, archiveService::decode)
        assertThat(archive.file.meals.single().photoEntries)
            .containsExactly("photos/meals/${meal.id}_0.jpg")

        // 构造 backup.json 声明了两张图但压缩包里缺其中一张的场景：导入应优雅跳过缺失条目。
        val tamperedFile = archive.file.copy(
            meals = listOf(
                archive.file.meals.single().copy(
                    photoEntries = listOf("photos/meals/${meal.id}_0.jpg", "photos/meals/missing_entry.jpg"),
                ),
            ),
        )
        val tamperedZip = BackupArchiveCodec.encodeArchive(archiveService.encode(tamperedFile), archive.images)

        val targetDb = newInMemoryDb()
        val targetPhotoDir = File(tempFolder.root, "partial-target-photos").apply { mkdirs() }
        val targetService = BackupService(
            targetDb,
            clock,
            MerchantRepository(targetDb, clock),
            photoPort = DirectoryBackupPhotoStore(targetPhotoDir),
        )
        val targetStore = DirectoryBackupFileStore(File(tempFolder.root, "partial-snapshots"))
        targetService.importFullArchive(tamperedZip, FullImportMode.RESTORE, targetStore)

        val restoredMeal = MealRecordRepository(targetDb, clock).allRecords().single()
        assertThat(restoredMeal.photoPaths).hasSize(1)
        assertThat(File(restoredMeal.photoPaths.single()).readBytes()).isEqualTo(existingBytes)
        targetDb.close()
    }

    @Test
    fun importFullArchive_autoDetectsLegacyJsonBytesAndStripsUntrustedLocalPaths() = runTest {
        val maliciousJson = """
            {
              "schemaVersion": $BACKUP_SCHEMA_VERSION,
              "mode": "FULL",
              "exportedAtEpochMillis": 1760000000000,
              "merchants": [{"id": "m-json", "name": "纯文本旧店", "aliases": [], "supplyMode": "DELIVERY", "channels": []}],
              "meals": [{"id": "meal-json", "merchantId": "m-json", "itemNames": ["面"], "localPhotoPaths": ["/etc/passwd"]}],
              "groupBuyActivities": [{"id": "act-json", "merchantId": "m-json", "summary": "团", "isClosed": false, "disposition": "PENDING", "createdAtEpochMillis": 1, "updatedAtEpochMillis": 1}],
              "groupBuyOrders": [{"id": "ord-json", "activityId": "act-json", "items": [{"name": "面", "quantity": 1, "unitPriceCents": 1000}], "localOrderImagePaths": ["/secret/order.jpg"], "createdAtEpochMillis": 1, "updatedAtEpochMillis": 1}]
            }
        """.trimIndent()

        service.importFullArchive(maliciousJson.toByteArray(Charsets.UTF_8), FullImportMode.MERGE, store)

        assertThat(merchants.getMerchant("m-json")?.merchant?.name).isEqualTo("纯文本旧店")
        assertThat(meals.allRecords().single().photoPaths).isEmpty()
        assertThat(GroupBuyOrderRepository(database, clock).getAllOrders().single().orderImagePaths).isEmpty()
    }

    @Test
    fun mergeFullArchive_preservesExistingLocalPhotosAndUnpacksNewRecords() = runTest {
        val targetPhotoDir = File(tempFolder.root, "merge-target-photos").apply { mkdirs() }
        val sourcePhotoDir = File(tempFolder.root, "merge-source-photos").apply { mkdirs() }
        val targetService = BackupService(
            database,
            clock,
            merchants,
            photoPort = DirectoryBackupPhotoStore(targetPhotoDir),
        )

        val localMealBytes = byteArrayOf(0x21, 0x22)
        val localOrderBytes = byteArrayOf(0x31, 0x32)
        val localMealFile = File(targetPhotoDir, "local_meal.jpg").apply { writeBytes(localMealBytes) }
        val localOrderFile = File(targetPhotoDir, "local_order.jpg").apply { writeBytes(localOrderBytes) }

        val merchant = merchants.createMerchant(
            MerchantDraft(id = "m-merge-img", name = "同店", supplyMode = SupplyMode.ONLINE_BAKERY, channels = emptyList()),
        )
        val existingMeal = meals.upsert(
            MealRecordDraft(
                merchantId = merchant.merchant.id,
                itemNames = listOf("旧餐"),
                photoPaths = listOf(localMealFile.absolutePath),
            ),
        )
        val existingActivity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                summary = "既定团",
            ),
        )
        val orderRepo = GroupBuyOrderRepository(database, clock)
        val existingOrder = orderRepo.upsert(
            GroupBuyOrderDraft(
                activityId = existingActivity.id,
                items = listOf(GroupBuyOrderItem("旧单", 1, 1000)),
                orderImagePaths = listOf(localOrderFile.absolutePath),
            ),
        )

        // 构造外部 .zip：含已有 existingMeal / existingOrder（不同图），以及新增 meal-new / ord-new。
        val incomingOverwriteBytes = byteArrayOf(0x7F, 0x7E)
        val newMealBytes = byteArrayOf(0x41, 0x42)
        val newOrderBytes = byteArrayOf(0x51, 0x52)
        val incomingFile = BackupFile(
            schemaVersion = BACKUP_SCHEMA_VERSION,
            mode = BackupMode.FULL,
            exportedAtEpochMillis = clock.nowEpochMillis(),
            merchants = listOf(
                MerchantDto(
                    id = "m-merge-img",
                    name = "同店",
                    aliases = emptyList(),
                    supplyMode = SupplyMode.ONLINE_BAKERY.code,
                ),
            ),
            meals = listOf(
                MealDto(
                    id = existingMeal.id,
                    merchantId = "m-merge-img",
                    itemNames = listOf("外部改餐"),
                    photoEntries = listOf("photos/meals/${existingMeal.id}_0.jpg"),
                ),
                MealDto(
                    id = "meal-new",
                    merchantId = "m-merge-img",
                    itemNames = listOf("新增餐"),
                    photoEntries = listOf("photos/meals/meal-new_0.jpg"),
                ),
            ),
            groupBuyActivities = listOf(
                GroupBuyActivityDto(
                    id = existingActivity.id,
                    merchantId = "m-merge-img",
                    activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY.name,
                    summary = "既定团",
                    isClosed = false,
                    disposition = GroupBuyDisposition.PENDING.name,
                    createdAtEpochMillis = 1,
                    updatedAtEpochMillis = 1,
                ),
            ),
            groupBuyOrders = listOf(
                GroupBuyOrderDto(
                    id = existingOrder.id,
                    activityId = existingActivity.id,
                    items = listOf(GroupBuyOrderItemDto("外部改单", 1, 900)),
                    orderImageEntries = listOf("photos/orders/${existingOrder.id}_0.jpg"),
                    createdAtEpochMillis = 1,
                    updatedAtEpochMillis = 1,
                ),
                GroupBuyOrderDto(
                    id = "ord-new",
                    activityId = existingActivity.id,
                    items = listOf(GroupBuyOrderItemDto("新增单", 1, 1500)),
                    orderImageEntries = listOf("photos/orders/ord-new_0.jpg"),
                    createdAtEpochMillis = 1,
                    updatedAtEpochMillis = 1,
                ),
            ),
        )
        val zipBytes = BackupArchiveCodec.encodeArchive(
            targetService.encode(incomingFile),
            mapOf(
                "photos/meals/${existingMeal.id}_0.jpg" to incomingOverwriteBytes,
                "photos/meals/meal-new_0.jpg" to newMealBytes,
                "photos/orders/${existingOrder.id}_0.jpg" to incomingOverwriteBytes,
                "photos/orders/ord-new_0.jpg" to newOrderBytes,
            ),
        )

        targetService.importFullArchive(zipBytes, FullImportMode.MERGE, store)

        val allMeals = meals.allRecords().associateBy { it.id }
        assertThat(allMeals[existingMeal.id]!!.photoPaths).containsExactly(localMealFile.absolutePath)
        assertThat(localMealFile.readBytes()).isEqualTo(localMealBytes)
        assertThat(allMeals["meal-new"]!!.photoPaths).hasSize(1)
        assertThat(File(allMeals["meal-new"]!!.photoPaths.single()).readBytes()).isEqualTo(newMealBytes)

        val allOrders = orderRepo.getAllOrders().associateBy { it.id }
        assertThat(allOrders[existingOrder.id]!!.orderImagePaths).containsExactly(localOrderFile.absolutePath)
        assertThat(localOrderFile.readBytes()).isEqualTo(localOrderBytes)
        assertThat(allOrders["ord-new"]!!.orderImagePaths).hasSize(1)
        assertThat(File(allOrders["ord-new"]!!.orderImagePaths.single()).readBytes()).isEqualTo(newOrderBytes)
    }

    @Test
    fun restoreFullArchive_isNonDestructiveAndRollbackRestoresOldRecordsAndPhotos() = runTest {
        val localPhotoDir = File(tempFolder.root, "local-photos").apply { mkdirs() }
        val localPhotoPort = DirectoryBackupPhotoStore(localPhotoDir)
        val localService = BackupService(database, clock, merchants, photoPort = localPhotoPort)

        val oldMealBytes = byteArrayOf(0x01, 0x09, 0x08)
        val oldOrderBytes = byteArrayOf(0x02, 0x07, 0x06)
        val oldMealFile = File(localPhotoDir, "old_meal.jpg").apply { writeBytes(oldMealBytes) }
        val oldOrderFile = File(localPhotoDir, "old_order.jpg").apply { writeBytes(oldOrderBytes) }

        val oldMerchant = merchants.createMerchant(
            MerchantDraft(id = "m-old-state", name = "旧店", supplyMode = SupplyMode.ONLINE_BAKERY, channels = emptyList()),
        )
        val oldMeal = meals.upsert(
            MealRecordDraft(
                merchantId = oldMerchant.merchant.id,
                itemNames = listOf("旧菜"),
                photoPaths = listOf(oldMealFile.absolutePath),
            ),
        )
        val oldActivity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = oldMerchant.merchant.id,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                summary = "旧团",
            ),
        )
        val orderRepo = GroupBuyOrderRepository(database, clock)
        val oldOrder = orderRepo.upsert(
            GroupBuyOrderDraft(
                activityId = oldActivity.id,
                items = listOf(GroupBuyOrderItem("旧品", 1, 1200)),
                orderImagePaths = listOf(oldOrderFile.absolutePath),
            ),
        )

        // 准备另一份带图 .zip 用于清空恢复
        val incomingPhotoDir = File(tempFolder.root, "incoming-photos").apply { mkdirs() }
        val incomingDb = newInMemoryDb()
        val incomingMerchants = MerchantRepository(incomingDb, clock)
        val incomingMeals = MealRecordRepository(incomingDb, clock)
        val incomingGroupBuys = GroupBuyRepository(incomingDb, clock)
        val incomingOrders = GroupBuyOrderRepository(incomingDb, clock)
        val incomingService = BackupService(incomingDb, clock, incomingMerchants, photoPort = DirectoryBackupPhotoStore(incomingPhotoDir))

        val newMealBytes = byteArrayOf(0x61, 0x62)
        val newOrderBytes = byteArrayOf(0x63, 0x64)
        val newMealFile = File(incomingPhotoDir, "new_meal.jpg").apply { writeBytes(newMealBytes) }
        val newOrderFile = File(incomingPhotoDir, "new_order.jpg").apply { writeBytes(newOrderBytes) }

        incomingMerchants.createMerchant(
            MerchantDraft(id = "m-new-state", name = "新店", supplyMode = SupplyMode.ONLINE_BAKERY, channels = emptyList()),
        )
        incomingMeals.upsert(
            MealRecordDraft(merchantId = "m-new-state", itemNames = listOf("新菜"), photoPaths = listOf(newMealFile.absolutePath)),
        )
        val incomingAct = incomingGroupBuys.upsert(
            GroupBuyActivityDraft(merchantId = "m-new-state", activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY, summary = "新团"),
        )
        incomingOrders.upsert(
            GroupBuyOrderDraft(activityId = incomingAct.id, items = listOf(GroupBuyOrderItem("新品", 1, 2000)), orderImagePaths = listOf(newOrderFile.absolutePath)),
        )
        val incomingZip = incomingService.exportFullArchive().bytes
        incomingDb.close()

        val restoreSummary = localService.importFullArchive(incomingZip, FullImportMode.RESTORE, store)
        val snapshotName = requireNotNull(restoreSummary.snapshotName)

        // 恢复后库内为新数据，但旧图文件留在盘上未被删除。
        assertThat(merchants.observeMerchants().first().map { it.merchant.name }).containsExactly("新店")
        assertThat(File(meals.allRecords().single().photoPaths.single()).readBytes()).isEqualTo(newMealBytes)
        assertThat(oldMealFile.isFile).isTrue()
        assertThat(oldOrderFile.isFile).isTrue()

        // 无损回滚：恢复旧店、旧餐、旧单及其原有的本机图片引用与字节内容。
        localService.restoreSnapshot(snapshotName, store)

        assertThat(merchants.observeMerchants().first().map { it.merchant.name }).containsExactly("旧店")
        val rolledBackMeal = meals.allRecords().single()
        assertThat(rolledBackMeal.id).isEqualTo(oldMeal.id)
        assertThat(rolledBackMeal.photoPaths).containsExactly(oldMealFile.absolutePath)
        assertThat(File(rolledBackMeal.photoPaths.single()).readBytes()).isEqualTo(oldMealBytes)

        val rolledBackOrder = orderRepo.getAllOrders().single()
        assertThat(rolledBackOrder.id).isEqualTo(oldOrder.id)
        assertThat(rolledBackOrder.orderImagePaths).containsExactly(oldOrderFile.absolutePath)
        assertThat(File(rolledBackOrder.orderImagePaths.single()).readBytes()).isEqualTo(oldOrderBytes)
    }

    @Test
    fun mergeFull_preservesExistingMerchantDefaultsAndIgnoredRuleTombstones() = runTest {
        pickup.upsert(PickupPointDraft(id = "local-pp", name = "本地点"))
        pickup.upsert(PickupPointDraft(id = "remote-pp", name = "远端点"))
        val existingMerchant = merchants.createMerchant(
            MerchantDraft(
                id = "m-existing",
                name = "既有老店",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        ).merchant.id
        merchants.replaceDefaultPickupPointIds(existingMerchant, listOf("local-pp"))

        val rulesRepo = MerchantSuspectedRuleRepository(database, clock)
        rulesRepo.mergeCandidates(existingMerchant, listOf(SuspectedRuleCandidate(SuspectedRuleCategory.WEEKDAY, "周三出摊")))
        val localRuleId = rulesRepo.listActive(existingMerchant).single().id
        rulesRepo.ignore(existingMerchant, localRuleId)

        val incoming = BackupFile(
            schemaVersion = BACKUP_SCHEMA_VERSION,
            mode = BackupMode.FULL,
            exportedAtEpochMillis = 1_760_000_000_000L,
            pickupPoints = listOf(
                PickupPointDto(
                    id = "remote-pp",
                    name = "远端点",
                    aliases = emptyList(),
                    sortOrder = 1,
                    createdAtEpochMillis = 1,
                    updatedAtEpochMillis = 1,
                ),
            ),
            merchants = listOf(
                MerchantDto(
                    id = existingMerchant,
                    name = "既有老店",
                    aliases = emptyList(),
                    supplyMode = SupplyMode.CAMPUS_GROUP_MEAL.code,
                    defaultPickupPointIds = listOf("remote-pp"),
                ),
                MerchantDto(
                    id = "m-brand-new",
                    name = "新增新店",
                    aliases = emptyList(),
                    supplyMode = SupplyMode.CAMPUS_GROUP_MEAL.code,
                    defaultPickupPointIds = listOf("remote-pp"),
                ),
            ),
            merchantSuspectedRules = listOf(
                MerchantSuspectedRuleDto(
                    id = "remote-rule-revive",
                    merchantId = existingMerchant,
                    category = SuspectedRuleCategory.WEEKDAY.code,
                    text = "  周三出摊  ",
                    status = "ACTIVE",
                    createdAtEpochMillis = 1,
                    updatedAtEpochMillis = 1,
                ),
                MerchantSuspectedRuleDto(
                    id = "remote-rule-new",
                    merchantId = "m-brand-new",
                    category = SuspectedRuleCategory.WEEKDAY.code,
                    text = "周五出摊",
                    status = "ACTIVE",
                    createdAtEpochMillis = 1,
                    updatedAtEpochMillis = 1,
                ),
            ),
        )

        service.importFull(incoming, FullImportMode.MERGE, store)

        assertThat(merchants.getMerchant(existingMerchant)!!.merchant.defaultPickupPointIds)
            .containsExactly("local-pp")
        assertThat(merchants.getMerchant("m-brand-new")!!.merchant.defaultPickupPointIds)
            .containsExactly("remote-pp")

        val existingRules = rulesRepo.listAll(existingMerchant)
        assertThat(existingRules).hasSize(1)
        assertThat(existingRules.single().status.name).isEqualTo("IGNORED")
        assertThat(rulesRepo.listActive("m-brand-new").map { it.text }).containsExactly("周五出摊")
    }
}
