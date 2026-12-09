package com.campuseats.recommend

import android.content.Context
import androidx.room.Room
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import androidx.test.core.app.ApplicationProvider

@org.junit.runner.RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LastAiRecommendationStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock()
        merchants = MerchantRepository(database, clock)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = TestFixtures.newTestDataStore(tempFolder.newFolder("prefs"), scope)
        preferences = UserPreferencesRepository(dataStore)
    }

    @After
    fun tearDown() {
        database.close()
        scope.cancel()
    }

    private fun store() = LastAiRecommendationStore(preferences, merchants, clock)

    private fun draft(name: String) = MerchantDraft(
        name = name,
        supplyMode = SupplyMode.DELIVERY,
        stance = MerchantStance.FAVORITE,
        channels = listOf(
            ChannelEntryDraft(
                platform = ChannelPlatform.MEITUAN,
                label = name,
                rawTarget = "campus-eats://$name",
                isPreferred = true,
            ),
        ),
    )

    private suspend fun aiResult(merchantId: String, reason: String): DailyRecommendationResult {
        val profile = merchants.observeMerchants().first().single { it.merchant.id == merchantId }
        val item = RecommendedMerchant(
            profile = profile,
            slot = RecommendSlot.SAFE,
            badge = "稳妥复购",
            reason = reason,
            bucket = CandidateBucket.SAFE,
        )
        return DailyRecommendationResult(items = listOf(item), source = RecommendationSource.AI, fallbackNotice = null)
    }

    @Test
    fun savedSuccess_isReadBackByNewInstanceWithDemandTimeAndItems() = runTest {
        val a = merchants.createMerchant(draft("麻辣香锅"))
        val savedAt = clock.nowEpochMillis()
        store().saveSuccess("想吃辣", null, aiResult(a.merchant.id, "回购辣香锅"))

        // 模拟进程重启：用同一 DataStore 新建仓储实例，从持久化读回。
        val restored = store().recall()

        assertThat(restored).isNotNull()
        assertThat(restored!!.demandSnapshot).isEqualTo("想吃辣")
        assertThat(restored.generatedAtEpochMillis).isEqualTo(savedAt)
        assertThat(restored.items.single().profile.merchant.id).isEqualTo(a.merchant.id)
        assertThat(restored.items.single().reason).isEqualTo("回购辣香锅")
    }

    @Test
    fun snapshotSurvivesCrossDayRebuild() = runTest {
        val a = merchants.createMerchant(draft("轻食沙拉"))
        store().saveSuccess(null, null, aiResult(a.merchant.id, "清淡不腻"))

        // 生成时间放在昨天，时钟推进到今天仍可回看。
        clock.advanceByMillis(25L * 3_600_000L)

        val restored = store().recall()
        assertThat(restored).isNotNull()
        assertThat(restored!!.items.single().profile.merchant.id).isEqualTo(a.merchant.id)
        assertThat(restored.demandSnapshot).isNull()
    }

    @Test
    fun recallingWithoutSave_returnsNull() = runTest {
        assertThat(store().recall()).isNull()
    }

    @Test
    fun corruptPersistentJson_returnsNull() = runTest {
        preferences.writeLastAiRecommendationJson("{not-valid-json")
        assertThat(store().recall()).isNull()
    }

    @Test
    fun merchantDeletedBetweenSaves_isDroppedOnRecall() = runTest {
        val a = merchants.createMerchant(draft("临时店"))
        store().saveSuccess(null, null, aiResult(a.merchant.id, "一次回购"))
        merchants.softDeleteMerchant(a.merchant.id)

        val restored = store().recall()
        assertThat(restored).isNull()
    }

    @Test
    fun secondSuccessfulSave_replacesPreviousSnapshot() = runTest {
        val first = merchants.createMerchant(draft("第一家"))
        val second = merchants.createMerchant(draft("第二家"))
        val firstStore = store()
        firstStore.saveSuccess("第一次需求", null, aiResult(first.merchant.id, "首推"))

        clock.advanceByMillis(3_600_000L)
        firstStore.saveSuccess("第二次需求", null, aiResult(second.merchant.id, "次推"))

        val restored = store().recall()
        assertThat(restored).isNotNull()
        assertThat(restored!!.demandSnapshot).isEqualTo("第二次需求")
        assertThat(restored.items.single().profile.merchant.id).isEqualTo(second.merchant.id)
    }
}
