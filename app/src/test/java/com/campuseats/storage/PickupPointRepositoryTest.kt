package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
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
class PickupPointRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var repository: PickupPointRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        repository = PickupPointRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun draft(
        name: String,
        aliases: List<String> = emptyList(),
        id: String? = null,
    ) = PickupPointDraft(id = id, name = name, aliases = aliases)

    @Test
    fun upsert_persistsNameAliasesAndTimestamps() = runTest {
        val saved = repository.upsert(draft("三饭", listOf("三饭自提点", " 三饭 ")))

        val all = repository.observeAll().first()
        assertThat(all).hasSize(1)
        assertThat(saved.name).isEqualTo("三饭")
        assertThat(saved.aliases).containsExactly("三饭自提点", "三饭")
        assertThat(saved.createdAtEpochMillis).isEqualTo(clock.nowEpochMillis())
    }

    @Test
    fun upsert_updatesExistingRecordAndMergesNormalizedName() = runTest {
        val saved = repository.upsert(draft("宿舍", listOf("宿舍楼下")))

        val updated = repository.upsert(
            draft(" 宿舍 ", listOf("南区宿舍", " 宿舍 "), id = saved.id),
        )

        assertThat(updated.id).isEqualTo(saved.id)
        assertThat(repository.observeAll().first()).hasSize(1)
        assertThat(updated.aliases).containsExactly("南区宿舍", "宿舍")

        // 不带 id 时命中同名归一化记录，并入更新，不另起重复行。
        repository.upsert(draft("三饭", listOf("三饭自提点")))
        repository.upsert(draft(" 三饭 ", aliases = listOf("三饭自提点")))
        assertThat(repository.observeAll().first()).hasSize(2)
        assertThat(repository.observeAll().first().first { it.name == "三饭" }.aliases)
            .containsExactly("三饭自提点")
    }

    @Test
    fun delete_removesRecord() = runTest {
        val saved = repository.upsert(draft("南门"))

        repository.delete(saved.id)

        assertThat(repository.observeAll().first()).isEmpty()
    }

    @Test
    fun moveUp_swapsWithPreviousAndKeepsOrder() = runTest {
        val first = repository.upsert(draft("宿舍"))
        val second = repository.upsert(draft("三饭"))
        val third = repository.upsert(draft("南门"))

        val after = repository.moveUp(second.id)

        assertThat(after.map { it.id }).containsExactly(second.id, first.id, third.id).inOrder()
        // 顶部条目上移保持不变。
        assertThat(repository.moveUp(after.first().id).map { it.id })
            .containsExactly(second.id, first.id, third.id).inOrder()
    }

    @Test
    fun moveDown_swapsWithNextAndKeepsOrder() = runTest {
        val first = repository.upsert(draft("宿舍"))
        val second = repository.upsert(draft("三饭"))

        val after = repository.moveDown(first.id)

        assertThat(after.map { it.id }).containsExactly(second.id, first.id).inOrder()
        // 底部条目下移保持不变。
        assertThat(repository.moveDown(after.last().id).map { it.id })
            .containsExactly(second.id, first.id).inOrder()
    }

    @Test
    fun addFavoritePoint_appendsNewAndReusesExistingByNormalizedName() = runTest {
        val first = repository.addFavoritePoint("三饭", listOf("三饭自提点"))

        val second = repository.addFavoritePoint(" 三饭 ")
        val third = repository.addFavoritePoint("南门", listOf("南区南门"))

        val all = repository.observeAll().first()
        assertThat(all).hasSize(2)
        assertThat(second.id).isEqualTo(first.id)
        assertThat(all.map { it.id }).containsExactly(first.id, third.id).inOrder()
        assertThat(all[1].aliases).containsExactly("南区南门")
    }

    @Test
    fun upsert_rejectsBlankName() = runTest {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { repository.upsert(draft("   ")) }
        }
    }
}
