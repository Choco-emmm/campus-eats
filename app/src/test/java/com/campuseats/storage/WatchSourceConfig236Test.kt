package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.campuseats.capture.GroupBuyCaptureOutcome
import com.campuseats.capture.GroupBuyCaptureService
import com.campuseats.parser.ParseMode
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.backup.BackupService
import com.campuseats.storage.backup.DirectoryBackupFileStore
import com.campuseats.storage.backup.FullImportMode
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeOcrEngine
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
class WatchSourceConfig236Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository
    private lateinit var backupService: BackupService

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_797_100_000_000L)
        watchSources = WatchSourceRepository(db, clock)
        merchants = MerchantRepository(db, clock)
        groupBuys = GroupBuyRepository(db, clock)
        leads = CaptureLeadRepository(db, clock, groupBuys)
        backupService = BackupService(db, clock, merchants = merchants)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun migration32To33_promotesSignalCreatesActivityToAnyNotification() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(32) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE `watch_sources` (
                                `id` TEXT NOT NULL PRIMARY KEY,
                                `merchantId` TEXT NOT NULL,
                                `sourceName` TEXT NOT NULL,
                                `sourceType` TEXT NOT NULL,
                                `enabled` INTEGER NOT NULL,
                                `signalCreatesActivity` INTEGER NOT NULL,
                                `triggerMode` TEXT NOT NULL
                            )
                            """.trimIndent(),
                        )
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build(),
        )
        val sqlite = helper.writableDatabase
        sqlite.execSQL(
            "INSERT INTO `watch_sources` VALUES ('ws-sig','m-1','接龙群','GROUP_CHAT',1,1,'CONDITIONAL')",
        )
        sqlite.execSQL(
            "INSERT INTO `watch_sources` VALUES ('ws-cond','m-1','闲聊群','GROUP_CHAT',1,0,'CONDITIONAL')",
        )

        CampusEatsDatabase.MIGRATION_32_33.migrate(sqlite)

        sqlite.query("SELECT id, triggerMode, signalCreatesActivity FROM watch_sources ORDER BY id").use { c ->
            assertThat(c.moveToFirst()).isTrue()
            assertThat(c.getString(0)).isEqualTo("ws-cond")
            assertThat(c.getString(1)).isEqualTo("CONDITIONAL")
            assertThat(c.getInt(2)).isEqualTo(0)

            assertThat(c.moveToNext()).isTrue()
            assertThat(c.getString(0)).isEqualTo("ws-sig")
            assertThat(c.getString(1)).isEqualTo("ANY_NOTIFICATION")
            assertThat(c.getInt(2)).isEqualTo(0)
        }
        helper.close()
    }

    @Test
    fun backupImport_legacySignalCreatesActivity_migratesToAnyNotificationAndAutoCreatesActivity() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "阿星甜品",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        watchSources.save(
            merchantId = merchant.merchant.id,
            sourceName = "阿星接龙群",
            sourceType = WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.CONDITIONAL,
        )
        val exported = backupService.exportFull()
        val legacyFile = exported.copy(
            watchSources = exported.watchSources.map {
                it.copy(
                    signalCreatesActivity = true,
                    triggerMode = TriggerMode.CONDITIONAL.name,
                )
            },
        )
        val legacyJson = backupService.encode(legacyFile)

        backupService.importFull(
            backupService.decode(legacyJson),
            FullImportMode.RESTORE,
            DirectoryBackupFileStore(File(tempFolder.root, "snapshots-236")),
        )

        val restored = watchSources.observeAll().first().single()
        assertThat(restored.triggerMode).isEqualTo(TriggerMode.ANY_NOTIFICATION)
        assertThat(restored.signalCreatesActivity).isFalse()

        val capture = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
            globalKeywordsProvider = { StoredKeywordList.seed() },
        )
        val outcome = capture.ingestNotification(
            groupKey = "阿星接龙群",
            messageId = "msg-1",
            text = "阿星甜品：今晚 20:00 取餐",
            epochMillis = clock.nowEpochMillis(),
        )
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(groupBuys.observeActivities().first()).hasSize(1)
    }

    @Test
    fun restoreGlobalKeywords_syncsBothKeywordListOpenAndTriggerKeywords() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "大麦三明治",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        val created = watchSources.save(
            merchantId = merchant.merchant.id,
            sourceName = "大麦订餐群",
            sourceType = WatchSourceType.GROUP_CHAT,
            keywordList = StoredKeywordList(open = listOf("自定义词")),
            triggerMode = TriggerMode.CONDITIONAL,
            parseMode = ParseMode.LOCAL_ONLY,
        )
        val global = StoredKeywordList(
            open = listOf("开团", "接龙", "下单"),
            stop = listOf("截单"),
            block = listOf("拼车"),
        )

        watchSources.restoreGlobalKeywords(created.id, global)

        val updated = watchSources.observeAll().first().single()
        assertThat(updated.keywordList.open).containsExactly("开团", "接龙", "下单")
        assertThat(updated.triggerKeywords).containsExactly("开团", "接龙", "下单")
        assertThat(updated.unifiedTriggerKeywords).containsExactly("开团", "接龙", "下单")
    }
}
