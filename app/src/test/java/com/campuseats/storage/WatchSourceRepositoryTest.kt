package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.WatchSourceType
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
class WatchSourceRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var repository: WatchSourceRepository
    private lateinit var merchantRepository: MerchantRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        repository = WatchSourceRepository(database, clock)
        merchantRepository = MerchantRepository(database, clock)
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

        repository.updateSource(saved.id, "午团群改名", listOf("广告"))
        val updated = repository.observeAll().first().single()
        assertThat(updated.sourceName).isEqualTo("午团群改名")
        assertThat(updated.ignoredKeywords).isEqualTo(listOf("广告"))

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
            ignoredKeywords = listOf("广告"),
        )
        repository.setEnabled(first.id, false)

        // 再次按同名保存：不带启停态与屏蔽词，不得把既有值覆盖回默认。
        repository.save("m-1", "栗子泥面包团", WatchSourceType.MERCHANT_DM)

        val row = repository.observeAll().first().single()
        assertThat(row.enabled).isFalse()
        assertThat(row.ignoredKeywords).containsExactly("广告")
        assertThat(row.sourceType).isEqualTo(WatchSourceType.MERCHANT_DM)
    }
}
