package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.notify.HostedBatchMessage
import com.campuseats.notify.HostedBatchRequest
import com.campuseats.parser.AuditedL2Transport
import com.campuseats.parser.L2ChatRequest
import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.L2Transport
import com.campuseats.parser.ParseInput
import com.campuseats.parser.ParseMode
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.purchase.AdviceContext
import com.campuseats.purchase.PurchaseContextBuilder
import com.campuseats.recommend.CandidateBucket
import com.campuseats.recommend.RecalledCandidate
import com.campuseats.recommend.RecommendationPromptBuilder
import com.campuseats.recommend.SlotContract
import com.campuseats.storage.AiEgressAuditRepository
import com.campuseats.storage.AiTokenUsageRepository
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.PantrySpaceSnapshot
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TasteProfile
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.backup.BackupService
import com.campuseats.storage.backup.DirectoryBackupFileStore
import com.campuseats.storage.backup.FullImportMode
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeOcrEngine
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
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
class NoteRouting237Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var auditRepo: AiEgressAuditRepository
    private lateinit var usageRepo: AiTokenUsageRepository
    private lateinit var backupService: BackupService

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_797_100_000_000L)
        merchants = MerchantRepository(db, clock)
        groupBuys = GroupBuyRepository(db, clock)
        leads = CaptureLeadRepository(db, clock, groupBuys)
        watchSources = WatchSourceRepository(db, clock)
        auditRepo = AiEgressAuditRepository(db, clock)
        usageRepo = AiTokenUsageRepository(db, clock)
        backupService = BackupService(db, clock, merchants = merchants)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun ac1_ac2_ruleNote_persistsInFullBackup_andStrippedInCampusTemplate() = runTest {
        val created = merchants.createMerchant(
            MerchantDraft(
                name = "幸福小院",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                notes = "微辣偏咸",
                ruleNote = "每天 11:30 截单，周三不开团",
                channels = emptyList(),
            ),
        )
        merchants.updateRuleNote(created.merchant.id, "每天 12:00 截单，周五加开晚餐")
        assertThat(merchants.getMerchant(created.merchant.id)?.merchant?.ruleNote)
            .isEqualTo("每天 12:00 截单，周五加开晚餐")

        // AC1: Full backup round-trip preserves ruleNote.
        val fullJson = backupService.encode(backupService.exportFull())
        val targetDb = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            CampusEatsDatabase::class.java,
        ).allowMainThreadQueries().build()
        val targetBackup = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        targetBackup.importFull(
            targetBackup.decode(fullJson),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snap-237")),
        )
        assertThat(MerchantRepository(targetDb, clock).getMerchant(created.merchant.id)?.merchant?.ruleNote)
            .isEqualTo("每天 12:00 截单，周五加开晚餐")
        targetDb.close()

        // AC2: Campus template strips ruleNote and notes.
        val template = backupService.exportTemplate()
        assertThat(template.merchants.single().ruleNote).isNull()
        assertThat(template.merchants.single().notes).isNull()
    }

    @Test
    fun ac3_ac4_recommendationAndPurchaseContext_respectMerchantNotesToggle_andExcludeRuleNote() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "阿星面包", supplyMode = SupplyMode.ONLINE_BAKERY)
        val profile = base.copy(
            merchant = base.merchant.copy(
                notes = "满88包邮，抹茶味好吃",
                ruleNote = "每周四晚8点发接龙",
            ),
        )
        val candidate = RecalledCandidate(
            profile = profile,
            bucket = CandidateBucket.SAFE,
            urgentCutoffAtEpochMillis = null,
            lastEatenAtEpochMillis = null,
            daysSinceLastEaten = null,
            recentGoodCount = 0,
            recentBadCount = 0,
            slotHits = 0,
            referencePriceCents = 2000L,
            likedItems = emptyList(),
            dislikedItems = emptyList(),
            oneShotMatched = false,
        )

        val recBuilder = RecommendationPromptBuilder()
        val recWithNotes = recBuilder.build(
            candidates = listOf(candidate),
            profile = TasteProfile(),
            activeStatuses = emptyList(),
            recentRecords = emptyList(),
            oneShotDemand = null,
            slot = null,
            ratio = SlotContract.Ratio(safe = 2, explore = 1),
            includeMerchantNotes = true,
        )
        assertThat(recWithNotes.userText).contains("满88包邮，抹茶味好吃")
        assertThat(recWithNotes.userText).doesNotContain("每周四晚8点发接龙")

        val recWithoutNotes = recBuilder.build(
            candidates = listOf(candidate),
            profile = TasteProfile(),
            activeStatuses = emptyList(),
            recentRecords = emptyList(),
            oneShotDemand = null,
            slot = null,
            ratio = SlotContract.Ratio(safe = 2, explore = 1),
            includeMerchantNotes = false,
        )
        assertThat(recWithoutNotes.userText).doesNotContain("满88包邮，抹茶味好吃")
        assertThat(recWithoutNotes.userText).doesNotContain("每周四晚8点发接龙")

        val adviceContext = AdviceContext(
            oneShotDemand = "补点面包",
            profile = TasteProfile(),
            activeStatuses = emptyList(),
            eligibleMerchants = listOf(profile),
            records = emptyList(),
            trackedItems = emptyList(),
            activities = emptyList(),
            pantryItems = emptyList(),
            snapshot = PantrySpaceSnapshot(zones = emptyList(), inflightOrders = emptyList()),
            nowEpochMillis = clock.nowEpochMillis(),
        )
        val purchaseBuilder = PurchaseContextBuilder()
        val adviceWithNotes = purchaseBuilder.build(adviceContext, includeMerchantNotes = true)
        assertThat(adviceWithNotes.userText).contains("满88包邮，抹茶味好吃")
        assertThat(adviceWithNotes.userText).doesNotContain("每周四晚8点发接龙")

        val adviceWithoutNotes = purchaseBuilder.build(adviceContext, includeMerchantNotes = false)
        assertThat(adviceWithoutNotes.userText).doesNotContain("满88包邮，抹茶味好吃")
        assertThat(adviceWithoutNotes.userText).doesNotContain("每周四晚8点发接龙")
    }

    @Test
    fun ac3_ac5_hostedBatch_respectsRedactionToggle_logsAuditAccurately_andNeverLeaksMerchantNotes() = runTest {
        val profile = merchants.createMerchant(
            MerchantDraft(
                name = "幸福小院",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                notes = "老板电话私人备忘SECRET999",
                ruleNote = "每天 11:30 截单",
                channels = emptyList(),
            ),
        )
        watchSources.save(
            merchantId = profile.merchant.id,
            sourceName = "幸福小院群",
            sourceType = WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.AI_HOSTED,
        )

        val capturedRequests = mutableListOf<L2ChatRequest>()
        var redactToggle = false
        val fakeDelegate = object : L2Transport {
            override suspend fun postChatCompletion(request: L2ChatRequest): Result<String> {
                capturedRequests += request
                return Result.success("""{"choices":[{"message":{"content":"{\"actions\":[{\"action\":\"SKIP\"}]}"}}]}""")
            }
        }
        val audited = AuditedL2Transport(
            delegate = fakeDelegate,
            auditRepository = auditRepo,
            usageRepository = usageRepo,
            clock = clock,
            redactBeforeSend = { redactToggle },
        )
        val l2Client = object : L2ParserClient {
            override suspend fun parse(input: ParseInput): Result<String> {
                val res = audited.postChatCompletion(
                    L2ChatRequest(
                        endpoint = "https://example.test/v1/chat/completions",
                        apiKey = "k",
                        model = "m",
                        systemPrompt = input.systemPrompt.orEmpty(),
                        userText = input.text,
                        module = input.module,
                        sourceLabel = input.sourceLabel,
                        redacted = input.redacted,
                        privateNotes = input.privateNotes,
                    ),
                )
                return res.map { """{"actions":[{"action":"SKIP"}]}""" }
            }
        }
        val capture = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
            l2Client = l2Client,
            redactBeforeSendProvider = { redactToggle },
        )

        val msg = "幸福小院开团，广工3号楼取餐，联系 13812345678，房间 402室，老板电话私人备忘SECRET999"

        // 1) Redaction OFF -> raw phone & room sent, audit redacted=false, merchant note STILL stripped!
        redactToggle = false
        capture.ingestHostedBatch(
            HostedBatchRequest(
                sourceKey = "幸福小院群",
                current = listOf(
                    HostedBatchMessage(
                        id = "m1",
                        text = msg,
                        epochMillis = clock.nowEpochMillis(),
                        channelTarget = null,
                        isOwnMessage = false,
                    ),
                ),
                history = emptyList(),
            ),
        )
        assertThat(capturedRequests).hasSize(1)
        assertThat(capturedRequests[0].userText).contains("13812345678")
        assertThat(capturedRequests[0].userText).contains("广工3号楼")
        assertThat(capturedRequests[0].userText).doesNotContain("老板电话私人备忘SECRET999")
        val logsAfterOff = auditRepo.observeLogs().first()
        assertThat(logsAfterOff.first().redacted).isFalse()

        // 2) Redaction ON -> phone & room redacted, campus building preserved, audit redacted=true!
        redactToggle = true
        capture.ingestHostedBatch(
            HostedBatchRequest(
                sourceKey = "幸福小院群",
                current = listOf(
                    HostedBatchMessage(
                        id = "m2",
                        text = msg,
                        epochMillis = clock.nowEpochMillis() + 1000,
                        channelTarget = null,
                        isOwnMessage = false,
                    ),
                ),
                history = emptyList(),
            ),
        )
        assertThat(capturedRequests).hasSize(2)
        assertThat(capturedRequests[1].userText).doesNotContain("13812345678")
        assertThat(capturedRequests[1].userText).contains("广工3号楼")
        assertThat(capturedRequests[1].userText).doesNotContain("老板电话私人备忘SECRET999")
        val logsAfterOn = auditRepo.observeLogs().first()
        assertThat(logsAfterOn.first().redacted).isTrue()
    }
}
