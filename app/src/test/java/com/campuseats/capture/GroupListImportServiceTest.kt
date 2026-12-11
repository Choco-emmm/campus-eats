package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionSupport
import com.campuseats.parser.StoredKeywordList
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2ParserClient
import com.campuseats.testutil.FakeOcrEngine
import com.campuseats.testutil.TestFixtures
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
class GroupListImportServiceTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var merchants: MerchantRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var ocrEngine: FakeOcrEngine
    private lateinit var l2Client: FakeL2ParserClient
    private lateinit var service: GroupListImportService
    private lateinit var existingMerchantId: String

    private val snapshotA = StoredKeywordList(open = listOf("接龙"))
    private val snapshotB = StoredKeywordList(open = listOf("拼团"))

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        watchSources = WatchSourceRepository(database, clock)
        val existing = merchants.createMerchant(
            MerchantDraft(
                name = "三饭栗子泥面包团",
                supplyMode = SupplyMode.DELIVERY,
                stance = MerchantStance.FAVORITE,
                channels = emptyList(),
            ),
        )
        existingMerchantId = existing.merchant.id
        ocrEngine = FakeOcrEngine()
        l2Client = FakeL2ParserClient()
        service = offlineService()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun offlineService(env: VisionEnvironment? = null): GroupListImportService =
        GroupListImportService(
            ocrEngine = ocrEngine,
            merchants = merchants,
            watchSources = watchSources,
            l2Client = l2Client,
            resolveVision = {
                env ?: VisionEnvironment(
                    VisionMode.OFFLINE_ONLY,
                    configured = true,
                    VisionSupport.SUPPORTED,
                    isOnline = true,
                )
            },
        )

    private fun decision(
        item: GroupListPreviewItem,
        selected: Boolean = true,
        name: String = item.name,
        merchantId: String? = item.existingMerchantId,
        bindAsSource: Boolean = true,
    ) = GroupListDecision(item, selected, name, merchantId, bindAsSource)

    @Test
    fun twoGroupsSameMerchant_boundIndependently_unboundRowSkipped() = runTest {
        ocrEngine.text = "三饭栗子泥面包团\n北门手作吐司群\n12:30\n[图片]\n12人"
        val analysis = service.analyze(listOf("uri-list")).getOrThrow()
        val preview = service.buildPreview(analysis)

        assertThat(preview.map { it.name }).containsExactly("三饭栗子泥面包团", "北门手作吐司群")
        assertThat(preview.first().existingMerchantId).isEqualTo(existingMerchantId)

        val previewUnbound = GroupListPreviewItem(key = "manual|闲聊", name = "闲聊小群")
        val summary = service.save(
            listOf(
                decision(preview[0], merchantId = existingMerchantId, bindAsSource = true),
                decision(preview[1], merchantId = existingMerchantId, bindAsSource = true),
                decision(previewUnbound, merchantId = existingMerchantId, bindAsSource = false),
            ),
            snapshotA,
        )

        assertThat(summary.bound).isEqualTo(2)
        assertThat(summary.skipped).isEqualTo(1)

        val sources = watchSources.observeAll().first()
        assertThat(sources).hasSize(2)
        sources.forEach { assertThat(it.merchantId).isEqualTo(existingMerchantId) }
        // 复用既有商家时，原印象不被导入决定覆盖。
        val merchant = merchants.observeMerchant(existingMerchantId).first()!!
        assertThat(merchant.merchant.stance).isEqualTo(MerchantStance.FAVORITE)
        // 新来源复制绑定时的全局词表快照。
        assertThat(sources.all { it.keywordList.open == listOf("接龙") }).isTrue()
    }

    @Test
    fun repeatImport_reusesExistingSource_keepsEnabledAndSnapshot() = runTest {
        ocrEngine.text = "三饭栗子泥面包团\n北门手作吐司群"
        val preview = service.buildPreview(service.analyze(listOf("uri-list")).getOrThrow())

        val decisions = listOf(
            decision(preview[0], merchantId = existingMerchantId),
            decision(preview[1], merchantId = existingMerchantId),
        )

        val first = service.save(decisions, snapshotA)
        assertThat(first.bound).isEqualTo(2)

        // 第二次导入同一会话归属：不产生重复来源，既有启停态与群词表快照保留。
        val second = service.save(decisions, snapshotB)
        assertThat(second.bound).isEqualTo(2)

        val sources = watchSources.observeAll().first()
        assertThat(sources).hasSize(2)
        assertThat(sources.all { it.enabled }).isTrue()
        assertThat(sources.all { it.keywordList.open == listOf("接龙") }).isTrue()
    }

    @Test
    fun unselectedAndBlankNames_skippedWithoutWrite() = runTest {
        val item = GroupListPreviewItem(key = "k|1", name = "北门手作吐司群")

        val summary = service.save(
            listOf(
                decision(item, selected = false),
                decision(item, selected = true, name = "   "),
            ),
            snapshotA,
        )

        assertThat(summary.bound).isEqualTo(0)
        assertThat(summary.skipped).isEqualTo(2)
        assertThat(watchSources.observeAll().first()).isEmpty()
    }

    @Test
    fun selectedRowWithoutMerchant_throwsBeforeAnyWrite() = runTest {
        val item = GroupListPreviewItem(key = "k|1", name = "北门手作吐司群")

        val failure = runCatching {
            service.save(listOf(decision(item, merchantId = null)), snapshotA)
        }

        assertThat(failure.isFailure).isTrue()
        assertThat(failure.exceptionOrNull()).hasMessageThat().contains("归属商家")
        assertThat(watchSources.observeAll().first()).isEmpty()
    }

    @Test
    fun visionDisabled_failsWithoutOcrOrL2Call() = runTest {
        val disabledEnv = VisionEnvironment(
            VisionMode.AI_ONLY,
            configured = false,
            VisionSupport.SUPPORTED,
            isOnline = true,
        )
        val disabledService = offlineService(disabledEnv)

        val result = disabledService.analyze(listOf("uri-list"))

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).isInstanceOf(VisionEntryDisabledException::class.java)
        assertThat(ocrEngine.requestedUris).isEmpty()
        assertThat(l2Client.callCount).isEqualTo(0)
    }
}
