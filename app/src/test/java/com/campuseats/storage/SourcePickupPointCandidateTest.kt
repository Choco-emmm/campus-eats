package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.PickupPointMatcher
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.ui.groupbuy.supportedPickupPointsFor
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 来源支持取餐点驱动活动候选：候选随归属商家变化，未知地名加入常用点后参与后续识别。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourcePickupPointCandidateTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var watchSourceRepository: WatchSourceRepository
    private lateinit var pickupPointRepository: PickupPointRepository
    private lateinit var merchantRepository: MerchantRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        watchSourceRepository = WatchSourceRepository(database, clock)
        pickupPointRepository = PickupPointRepository(database, clock)
        merchantRepository = MerchantRepository(database, clock)
    }

    @After
    fun tearDown() = database.close()

    private suspend fun seedMerchant(id: String) {
        merchantRepository.createMerchant(
            MerchantDraft(id = id, name = "商家$id", supplyMode = SupplyMode.DELIVERY, channels = emptyList()),
        )
    }

    private suspend fun seedPoint(id: String, name: String): PickupPoint =
        pickupPointRepository.upsert(PickupPointDraft(id = id, name = name))

    @Test
    fun candidatesFollowOwningMerchantSourceConfig() = runTest {
        seedMerchant("m-1")
        seedMerchant("m-2")
        seedPoint("p-1", "三饭")
        seedPoint("p-2", "南门")

        watchSourceRepository.save(
            merchantId = "m-1",
            sourceName = "一号群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = listOf("p-1"),
        )
        watchSourceRepository.save(
            merchantId = "m-2",
            sourceName = "二号群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = listOf("p-2"),
        )

        val sources = watchSourceRepository.observeAll().first()
        val points = pickupPointRepository.listAll()

        assertThat(supportedPickupPointsFor(sources, points, "m-1").map { it.name })
            .containsExactly("三饭")
        assertThat(supportedPickupPointsFor(sources, points, "m-2").map { it.name })
            .containsExactly("南门")
        assertThat(supportedPickupPointsFor(sources, points, null)).isEmpty()
        assertThat(supportedPickupPointsFor(sources, points, "m-3")).isEmpty()
    }

    @Test
    fun inlineAddedPointFeedsSourceConfigAndLaterRecognition() = runTest {
        seedMerchant("m-1")
        val saved = watchSourceRepository.save(
            merchantId = "m-1",
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = emptyList(),
        )

        // 消息里出现未知地名：就地加入常用点，并挂到该来源支持集合上。
        val added = pickupPointRepository.addFavoritePoint("七饭天台")
        watchSourceRepository.replaceSupportedPointIds(saved.id, listOf(added.id))

        val supported = watchSourceRepository.listSupportedPoints(saved.id)
        assertThat(supported.map { it.name }).containsExactly("七饭天台")

        // 后续识别生效：同一地名出现在团购原文里能被匹配到该点。
        val hits = PickupPointMatcher().match("七饭天台自提，18:00 前取", supported)
        assertThat(hits.map { it.point.id }).containsExactly(added.id)
    }

    @Test
    fun candidatesFallBackToMerchantDefaultsWhenSourcesEmpty() = runTest {
        seedMerchant("m-1")
        seedPoint("p-1", "三饭")
        seedPoint("p-2", "南门")
        merchantRepository.replaceDefaultPickupPointIds("m-1", listOf("p-1", "p-2"))
        val merchant = merchantRepository.getMerchant("m-1")!!.merchant
        val points = pickupPointRepository.listAll()

        assertThat(
            supportedPickupPointsFor(emptyList(), points, "m-1", merchant.defaultPickupPointIds)
                .map { it.name },
        ).containsExactly("三饭", "南门").inOrder()

        assertThat(
            supportedPickupPointsFor(emptyList(), points, "m-1", merchant)
                .map { it.name },
        ).containsExactly("三饭", "南门").inOrder()

        assertThat(
            supportedPickupPointsFor(emptyList(), points, "m-1", listOf(merchant))
                .map { it.name },
        ).containsExactly("三饭", "南门").inOrder()
    }

    @Test
    fun candidatesFallBackToMerchantDefaultsWhenSourceOwnPointsEmpty_andOverrideWhenNonEmpty() = runTest {
        seedMerchant("m-1")
        seedMerchant("m-2")
        seedPoint("p-1", "三饭")
        seedPoint("p-2", "南门")
        merchantRepository.replaceDefaultPickupPointIds("m-1", listOf("p-1"))
        merchantRepository.replaceDefaultPickupPointIds("m-2", listOf("p-1"))

        watchSourceRepository.save(
            merchantId = "m-1",
            sourceName = "继承默认群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = emptyList(),
        )
        watchSourceRepository.save(
            merchantId = "m-2",
            sourceName = "独立覆盖群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = listOf("p-2"),
        )

        val sources = watchSourceRepository.observeAll().first()
        val points = pickupPointRepository.listAll()
        val m1 = merchantRepository.getMerchant("m-1")!!.merchant
        val m2 = merchantRepository.getMerchant("m-2")!!.merchant

        assertThat(supportedPickupPointsFor(sources, points, "m-1", m1).map { it.name })
            .containsExactly("三饭")
        assertThat(supportedPickupPointsFor(sources, points, "m-2", m2).map { it.name })
            .containsExactly("南门")
    }
}
