package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantShareImporterTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var importer: MerchantShareImporter

    private val meituanCandidate = SharedChannelCandidate(
        platform = ChannelPlatform.MEITUAN,
        rawTarget = "https://dpurl.cn/AbCdEf",
        label = "美团",
        candidateMerchantName = "甜品商家A",
        isCode = false,
    )

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock()
        merchants = MerchantRepository(database, clock)
        importer = MerchantShareImporter(merchants)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun attachToExisting_appendsChannelKeepsGroupsAndMakesItPreferred() = runTest {
        val group = merchants.createGroup("午饭")
        val existing = merchants.createMerchant(
            MerchantDraft(
                name = "甜品商家A",
                aliases = listOf("甜品A"),
                supplyMode = SupplyMode.DELIVERY,
                stance = MerchantStance.FAVORITE,
                groupIds = setOf(group.id),
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MEITUAN,
                        label = "美团旧入口",
                        rawTarget = "https://dpurl.cn/Old",
                        isPreferred = true,
                    )
                ),
            )
        )

        val updated = importer.attachToExisting(meituanCandidate, existing.merchant.id)

        assertThat(updated.channels).hasSize(2)
        assertThat(updated.preferredChannel?.rawTarget).isEqualTo("https://dpurl.cn/AbCdEf")
        assertThat(updated.merchant.aliases).containsExactly("甜品A")
        assertThat(updated.groups.map { it.id }).containsExactly(group.id)
        assertThat(updated.merchant.stance).isEqualTo(MerchantStance.FAVORITE)
        // 旧入口不被删除，只让位首选
        assertThat(updated.channels.map { it.rawTarget }).contains("https://dpurl.cn/Old")
    }

    @Test
    fun attachToExisting_isIdempotentForSameTarget() = runTest {
        val existing = importer.createMerchant(meituanCandidate, "甜品商家A")

        val again = importer.attachToExisting(meituanCandidate, existing.merchant.id)

        assertThat(again.channels).hasSize(1)
    }

    @Test
    fun attachToExisting_completesNameOnlyChannelInsteadOfAddingDuplicate() = runTest {
        val existing = merchants.createMerchant(
            MerchantDraft(
                name = "甜品商家A",
                supplyMode = SupplyMode.DELIVERY,
                stance = MerchantStance.FAVORITE,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MEITUAN,
                        label = "甜品商家A",
                        rawTarget = "甜品商家A",
                        isPreferred = true,
                    )
                ),
            )
        )

        val updated = importer.attachToExisting(meituanCandidate, existing.merchant.id)

        assertThat(updated.channels).hasSize(1)
        assertThat(updated.channels.single().rawTarget).isEqualTo("https://dpurl.cn/AbCdEf")
        assertThat(updated.channels.single().isPreferred).isTrue()
    }

    @Test
    fun createMerchant_usesCandidateNameWhenBlankAndRejectsEmptyName() = runTest {
        val created = importer.createMerchant(meituanCandidate, "  ")

        assertThat(created.merchant.name).isEqualTo("甜品商家A")
        assertThat(created.merchant.supplyMode).isEqualTo(SupplyMode.DELIVERY)
        assertThat(created.merchant.stance).isEqualTo(MerchantStance.TO_EXPLORE)
        assertThat(created.preferredChannel?.platform).isEqualTo(ChannelPlatform.MEITUAN)

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                importer.createMerchant(meituanCandidate.copy(candidateMerchantName = null), " ")
            }
        }
    }
}
