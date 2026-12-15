package com.campuseats.storage

import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.DAY_MILLIS
import com.campuseats.parser.WatchSourceType
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DurableInboxRepositoryTest {
    private val now = 1_760_000_000_000L
    private val clock = FakeClock(now)
    private val db = TestFixtures.newInMemoryDb(ApplicationProvider.getApplicationContext())
    private val inbox = DurableInboxRepository(db, clock)
    private val sources = WatchSourceRepository(db, clock)

    @After
    fun close() = db.close()

    private suspend fun bind(merchantId: String, vararg names: String) {
        MerchantRepository(db, clock).createMerchant(
            MerchantDraft(id = merchantId, name = merchantId, supplyMode = SupplyMode.DELIVERY, channels = emptyList()),
        )
        names.forEach { sources.save(merchantId, it, WatchSourceType.GROUP_CHAT) }
    }

    private suspend fun enqueue(key: String, time: Long) =
        inbox.enqueue(InboxEnqueueRequest(key, "$key-$time", "开团", time))

    @Test
    fun onlyUniquelyBoundSourcesRetainSevenDaysFromReceipt() = runTest {
        bind("A", "A 群", "同名群")
        bind("B", "同名 群")
        val time = now - 1000
        val entry = enqueue("a群", time)
        assertThat(entry.expiresAt).isEqualTo(time + 7 * DAY_MILLIS)
        assertThat(entry.merchantId).isEqualTo("A")
        assertThat(enqueue("同名群", time).expiresAt).isEqualTo(time + 2 * DAY_MILLIS)
        assertThat(enqueue("陌生群", time).expiresAt).isEqualTo(time + 2 * DAY_MILLIS)
    }

    @Test
    fun recoveryTrimsOnlyOverflowingBoundSourcesByReceiptTime() = runTest {
        bind("A", "Bobo", "小群")
        val small = enqueue("小群", now - 1000)
        repeat(82) {
            enqueue(if (it % 2 == 0) "Bobo" else " BO BO ", now - it)
            enqueue("未绑定", now - it)
        }
        inbox.recover()
        val rows = inbox.observeAll().first()
        assertThat(rows.filter { it.sourceKey in setOf("Bobo", " BO BO ") }.map { it.receivedAt })
            .containsExactlyElementsIn((0..79).map { now - it })
        assertThat(rows).contains(small)
        assertThat(rows.count { it.sourceKey == "未绑定" }).isEqualTo(82)
    }

    @Test
    fun samplesAndCountIncludeOnlyCurrentBoundSourcesAndUnexpiredRows() = runTest {
        bind("A", "早 餐", "晚餐", "旧群")
        bind("B", "隔壁群")
        val last = enqueue("晚餐", now)
        val first = enqueue("早餐", now - 6 * DAY_MILLIS)
        inbox.markDone(first.id)
        enqueue("早餐", now - 7 * DAY_MILLIS)
        enqueue("早餐", now + 1)
        enqueue("隔壁群", now)
        enqueue("旧群", now)
        sources.delete(sources.listForMerchant("A").single { it.sourceName == "旧群" }.id)

        val samples = inbox.listRecentForMerchant("A")
        assertThat(samples.map { it.id }).containsExactly(first.id, last.id).inOrder()
        assertThat(inbox.countRecentForMerchant("A")).isEqualTo(2)
    }
}
