package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.ParseMode
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.TriggerAttachmentKind
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WatchSourceRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var repository: WatchSourceRepository
    private lateinit var merchantRepository: MerchantRepository
    private lateinit var pickupPointRepository: PickupPointRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        repository = WatchSourceRepository(database, clock)
        merchantRepository = MerchantRepository(database, clock)
        pickupPointRepository = PickupPointRepository(database, clock)
    }

    private suspend fun seedPoint(id: String, name: String) {
        pickupPointRepository.upsert(PickupPointDraft(id = id, name = name))
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun seedMerchant(id: String) {
        merchantRepository.createMerchant(
            MerchantDraft(
                id = id,
                name = "商家$id",
                supplyMode = SupplyMode.DELIVERY,
                channels = emptyList(),
            ),
        )
    }

    @Test
    fun saveToggleUpdateKeywordsDeleteRoundTrip() = runTest {
        seedMerchant("m-1")
        val saved = repository.save(
            merchantId = "m-1",
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
        )
        assertThat(saved.enabled).isTrue()

        repository.setEnabled(saved.id, false)
        assertThat(repository.observeAll().first().single().enabled).isFalse()

        repository.updateSource(
            saved.id,
            "午团群改名",
            StoredKeywordList(block = listOf("广告")),
        )
        val updated = repository.observeAll().first().single()
        assertThat(updated.sourceName).isEqualTo("午团群改名")
        assertThat(updated.keywordList.block).isEqualTo(listOf("广告"))

        repository.delete(saved.id)
        assertThat(repository.observeAll().first()).isEmpty()
    }

    @Test
    fun saveDedupsSameMerchantAndNormalizedName() = runTest {
        seedMerchant("m-1")
        repository.save("m-1", " 栗子泥面包团 ", WatchSourceType.GROUP_CHAT)
        repository.save("m-1", "栗子泥面包团", WatchSourceType.GROUP_CHAT)
        assertThat(repository.observeAll().first()).hasSize(1)
    }

    @Test
    fun saveDedupKeepsEnabledStateAndIgnoredKeywords() = runTest {
        seedMerchant("m-1")
        val first = repository.save(
            "m-1",
            "栗子泥面包团",
            WatchSourceType.GROUP_CHAT,
            keywordList = StoredKeywordList(block = listOf("广告")),
        )
        repository.setEnabled(first.id, false)

        // 再次按同名保存：不带启停态与群词表，不得把既有值覆盖回默认。
        repository.save("m-1", "栗子泥面包团", WatchSourceType.MERCHANT_DM)

        val row = repository.observeAll().first().single()
        assertThat(row.enabled).isFalse()
        assertThat(row.keywordList.block).containsExactly("广告")
        assertThat(row.sourceType).isEqualTo(WatchSourceType.MERCHANT_DM)
    }

    @Test
    fun restoreGlobalKeywords_overridesGroupListWithGlobalSnapshot() = runTest {
        seedMerchant("m-1")
        val global = StoredKeywordList(
            open = listOf("开团", "接龙"),
            stop = listOf("截单"),
            block = listOf("广告"),
        )
        val saved = repository.save(
            "m-1",
            "午团群",
            WatchSourceType.GROUP_CHAT,
            keywordList = StoredKeywordList(open = listOf("出炉"), stop = emptyList(), block = emptyList()),
        )

        repository.restoreGlobalKeywords(saved.id, global)

        val row = repository.observeAll().first().single()
        assertThat(row.keywordList.open).containsExactly("开团", "接龙")
        assertThat(row.keywordList.stop).containsExactly("截单")
        assertThat(row.keywordList.block).containsExactly("广告")
        assertThat(row.keywordList.open).doesNotContain("出炉")
    }

    @Test
    fun saveAttachesSupportedPickupPoints_asSetOrderIndependent() = runTest {
        seedMerchant("m-1")
        seedPoint("p-1", "三饭")
        seedPoint("p-2", "南门")

        val saved = repository.save(
            merchantId = "m-1",
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            keywordList = StoredKeywordList(),
            pickupPointIds = listOf("p-2", "p-1"),
        )

        val source = repository.observeAll().first().single()
        assertThat(source.pickupPointIds).containsExactly("p-1", "p-2")
        assertThat(repository.listSupportedPointIds(saved.id)).containsExactly("p-1", "p-2")
        assertThat(repository.listSupportedPoints(saved.id).map { it.name })
            .containsExactly("三饭", "南门")
    }

    @Test
    fun replaceSupportedPoints_replacesWholeSetAndAllowsClear() = runTest {
        seedMerchant("m-1")
        seedPoint("p-1", "三饭")
        seedPoint("p-2", "南门")
        seedPoint("p-3", "东门")
        val saved = repository.save(
            merchantId = "m-1",
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = listOf("p-1"),
        )

        repository.replaceSupportedPointIds(saved.id, listOf("p-3", "p-2"))
        assertThat(repository.listSupportedPointIds(saved.id)).containsExactly("p-2", "p-3")

        repository.replaceSupportedPointIds(saved.id, emptyList())
        assertThat(repository.listSupportedPointIds(saved.id)).isEmpty()
        assertThat(repository.observeAll().first().single().pickupPointIds).isEmpty()
    }

    @Test
    fun replaceSupportedPoints_isIdempotent() = runTest {
        seedMerchant("m-1")
        seedPoint("p-1", "三饭")
        seedPoint("p-2", "南门")
        val saved = repository.save(
            merchantId = "m-1",
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = listOf("p-1", "p-2"),
        )

        repository.replaceSupportedPointIds(saved.id, listOf("p-1", "p-2"))
        repository.replaceSupportedPointIds(saved.id, listOf("p-1", "p-2"))

        assertThat(repository.listSupportedPointIds(saved.id)).containsExactly("p-1", "p-2")
        assertThat(database.sourcePickupPointDao().countAll()).isEqualTo(2)
    }

    @Test
    fun deletingPickupPoint_cascadesLinksWithoutRemovingSource() = runTest {
        seedMerchant("m-1")
        seedPoint("p-1", "三饭")
        seedPoint("p-2", "南门")
        val saved = repository.save(
            merchantId = "m-1",
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = listOf("p-1", "p-2"),
        )

        pickupPointRepository.delete("p-1")

        // 级联清理：p-1 关联行消失，p-2 关联完好，来源本身不被误删。
        assertThat(database.sourcePickupPointDao().countAll()).isEqualTo(1)
        assertThat(repository.listSupportedPointIds(saved.id)).containsExactly("p-2")
        val source = repository.observeAll().first().single()
        assertThat(source.id).isEqualTo(saved.id)
        assertThat(source.pickupPointIds).containsExactly("p-2")
    }

    @Test
    fun listSupportedPointIds_unknownSourceReturnsEmpty() = runTest {
        assertThat(repository.listSupportedPointIds("missing")).isEmpty()
    }

    @Test
    fun remembersLastPickedPickupPoint_andCanSwitchAndClear() = runTest {
        seedMerchant("m-1")
        seedPoint("p-1", "三饭")
        seedPoint("p-2", "南门")
        val saved = repository.save(
            merchantId = "m-1",
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = listOf("p-1", "p-2"),
        )

        assertThat(repository.getLastPickupPointId(saved.id)).isNull()

        repository.setLastPickupPointId(saved.id, "p-1")
        assertThat(repository.getLastPickupPointId(saved.id)).isEqualTo("p-1")
        assertThat(repository.observeAll().first().single().lastPickupPointId).isEqualTo("p-1")

        // 一键切换到另一个点。
        repository.setLastPickupPointId(saved.id, "p-2")
        assertThat(repository.getLastPickupPointId(saved.id)).isEqualTo("p-2")

        // 清除记忆。
        repository.setLastPickupPointId(saved.id, null)
        assertThat(repository.getLastPickupPointId(saved.id)).isNull()
    }

    @Test
    fun reSavingSource_preservesLastPickedPickupPoint() = runTest {
        seedMerchant("m-1")
        seedPoint("p-1", "三饭")
        val saved = repository.save("m-1", "午团群", WatchSourceType.GROUP_CHAT)
        repository.setLastPickupPointId(saved.id, "p-1")

        // 再次按同名保存（不带记忆）：不得把上次选择覆盖回空。
        repository.save("m-1", "午团群", WatchSourceType.GROUP_CHAT)

        assertThat(repository.getLastPickupPointId(saved.id)).isEqualTo("p-1")
    }

    @Test
    fun newlySavedSource_defaultsToAnyNotificationAndLocalOnly() = runTest {
        seedMerchant("m-1")

        val saved = repository.save("m-1", "午团群", WatchSourceType.GROUP_CHAT)
        val source = repository.observeAll().first().single()

        // 新建来源默认收到即触发；空条件静默丢弃只会来自用户在条件配置里主动取消全部勾选。
        assertThat(source.triggerMode).isEqualTo(TriggerMode.ANY_NOTIFICATION)
        assertThat(source.triggerAtAll).isFalse()
        assertThat(source.triggerSenders).isEmpty()
        assertThat(source.triggerAttachments).isEmpty()
        assertThat(source.triggerKeywords).isEmpty()
        assertThat(source.parseMode).isEqualTo(ParseMode.LOCAL_ONLY)
        assertThat(saved.parseMode).isEqualTo(ParseMode.LOCAL_ONLY)
    }

    @Test
    fun saveStoresTriggerAndParseConfig_roundTrip() = runTest {
        seedMerchant("m-1")

        val saved = repository.save(
            merchantId = "m-1",
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.CONDITIONAL,
            triggerAtAll = true,
            triggerSenders = listOf("客服小王", " 阿莉 "),
            triggerAttachments = listOf(TriggerAttachmentKind.MINI_PROGRAM, TriggerAttachmentKind.IMAGE),
            triggerKeywords = listOf("开团", "接龙"),
            parseMode = ParseMode.AI_HOSTED,
        )

        val source = repository.observeAll().first().single()
        assertThat(source.id).isEqualTo(saved.id)
        assertThat(source.triggerMode).isEqualTo(TriggerMode.CONDITIONAL)
        assertThat(source.triggerAtAll).isTrue()
        assertThat(source.triggerSenders).containsExactly("客服小王", "阿莉")
        assertThat(source.triggerAttachments)
            .containsExactly(TriggerAttachmentKind.MINI_PROGRAM, TriggerAttachmentKind.IMAGE)
        assertThat(source.triggerKeywords).containsExactly("开团", "接龙")
        assertThat(source.parseMode).isEqualTo(ParseMode.AI_HOSTED)
    }

    @Test
    fun updateTriggerConfig_replacesWholeConfigAndClearsConditions() = runTest {
        seedMerchant("m-1")
        val saved = repository.save("m-1", "午团群", WatchSourceType.GROUP_CHAT)
        repository.updateTriggerConfig(
            id = saved.id,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.LOCAL_ONLY,
            triggerAtAll = false,
            triggerSenders = listOf("客服小王"),
            triggerAttachments = listOf(TriggerAttachmentKind.LINK),
            triggerKeywords = emptyList(),
        )

        val source = repository.observeAll().first().single()
        assertThat(source.triggerMode).isEqualTo(TriggerMode.ANY_NOTIFICATION)
        assertThat(source.parseMode).isEqualTo(ParseMode.LOCAL_ONLY)
        assertThat(source.triggerSenders).containsExactly("客服小王")
        assertThat(source.triggerAttachments).containsExactly(TriggerAttachmentKind.LINK)
        assertThat(source.triggerKeywords).isEmpty()

        repository.updateTriggerConfig(
            id = saved.id,
            triggerMode = TriggerMode.CONDITIONAL,
            parseMode = ParseMode.LOCAL_ONLY,
            triggerAtAll = false,
            triggerSenders = emptyList(),
            triggerAttachments = emptyList(),
            triggerKeywords = emptyList(),
        )
        val cleared = repository.observeAll().first().single()
        assertThat(cleared.triggerSenders).isEmpty()
        assertThat(cleared.triggerAttachments).isEmpty()
        assertThat(cleared.triggerKeywords).isEmpty()
    }

    @Test
    fun reSavingSource_preservesTriggerConfig() = runTest {
        seedMerchant("m-1")
        val saved = repository.save(
            "m-1",
            "午团群",
            WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            triggerSenders = listOf("客服小王"),
            triggerAttachments = listOf(TriggerAttachmentKind.MINI_PROGRAM),
            triggerKeywords = listOf("开团"),
            parseMode = ParseMode.AI_HOSTED,
        )

        // 再次按同名保存（不带触发配置）：既有闸门 / 解析方式不得被覆盖回默认。
        repository.save("m-1", "午团群", WatchSourceType.GROUP_CHAT)

        val source = repository.observeAll().first().single()
        assertThat(source.triggerMode).isEqualTo(TriggerMode.ANY_NOTIFICATION)
        assertThat(source.triggerSenders).containsExactly("客服小王")
        assertThat(source.triggerAttachments).containsExactly(TriggerAttachmentKind.MINI_PROGRAM)
        assertThat(source.triggerKeywords).containsExactly("开团")
        assertThat(source.parseMode).isEqualTo(ParseMode.AI_HOSTED)
    }

    @Test
    fun concurrentRenameAndTriggerConfigSave_keepBothEdits() = runTest {
        seedMerchant("m-1")
        val saved = repository.save("m-1", "午团群", WatchSourceType.GROUP_CHAT)
        val block = StoredKeywordList(block = listOf("外卖红包"))

        // 界面上「保存来源」与「保存触发条件」是两次独立调用：并发回写时后写的一方不得带回旧快照。
        repeat(20) { round ->
            val name = "晚团群$round"
            val barrier = CompletableDeferred<Unit>()
            val rename = launch {
                barrier.await()
                repository.updateSource(saved.id, name, block)
            }
            val trigger = launch {
                barrier.await()
                repository.updateTriggerConfig(
                    id = saved.id,
                    triggerMode = TriggerMode.CONDITIONAL,
                    parseMode = ParseMode.AI_HOSTED,
                    triggerAtAll = false,
                    triggerSenders = listOf("客服小王"),
                    triggerAttachments = emptyList(),
                    triggerKeywords = listOf("开团"),
                )
            }
            barrier.complete(Unit)
            rename.join()
            trigger.join()

            val source = repository.observeAll().first().single()
            assertThat(source.sourceName).isEqualTo(name)
            assertThat(source.keywordList.block).containsExactly("外卖红包")
            assertThat(source.parseMode).isEqualTo(ParseMode.AI_HOSTED)
            assertThat(source.triggerSenders).containsExactly("客服小王")
            assertThat(source.triggerKeywords).containsExactly("开团")
        }
    }
}
