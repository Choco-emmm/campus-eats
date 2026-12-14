package com.campuseats.storage

import com.campuseats.core.DAY_MILLIS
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

/**
 * 未绑定群静默名单与近 7 天丢弃计数：默认空态、屏蔽 / 恢复持久化、归一化比较、
 * 丢弃事件按 7 天窗口裁剪，窗口外事件不计入降噪引导。
 */
class UserPreferencesMuteUnboundGroupTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var prefsScope: CoroutineScope
    private lateinit var clock: FakeClock
    private lateinit var preferences: UserPreferencesRepository

    @Before
    fun setUp() {
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        clock = FakeClock(1_760_000_000_000L)
        val prefsDir = tempFolder.newFolder("mute_unbound_prefs")
        val dataStore = TestFixtures.newTestDataStore(prefsDir, prefsScope)
        preferences = UserPreferencesRepository(dataStore, clock)
    }

    @After
    fun tearDown() {
        prefsScope.cancel()
    }

    @Test
    fun freshDataStore_muteListAndDiscardCountsAreEmpty() = runTest {
        assertThat(preferences.observeMutedUnboundGroups().first()).isEmpty()
        assertThat(preferences.observeUnboundGroupDiscardCounts().first()).isEmpty()
    }

    @Test
    fun addMutedGroup_persistsAndDedupesByNormalizedName() = runTest {
        preferences.addMutedUnboundGroup(" 夜宵拼团群 ")
        preferences.addMutedUnboundGroup("夜宵拼团群")
        preferences.addMutedUnboundGroup("夜宵 拼团群")

        assertThat(preferences.observeMutedUnboundGroups().first()).hasSize(1)
        assertThat(preferences.isMutedUnboundGroup("夜宵拼团群")).isTrue()
        assertThat(preferences.isMutedUnboundGroup(" 夜宵 拼团群 ")).isTrue()
        assertThat(preferences.isMutedUnboundGroup("甜品福利群")).isFalse()
    }

    @Test
    fun removeMutedGroup_restoresListening() = runTest {
        preferences.addMutedUnboundGroup("夜宵拼团群")
        preferences.addMutedUnboundGroup("甜品福利群")

        preferences.removeMutedUnboundGroup("夜宵拼团群")

        assertThat(preferences.observeMutedUnboundGroups().first()).containsExactly("甜品福利群")
        assertThat(preferences.isMutedUnboundGroup("夜宵拼团群")).isFalse()
    }

    @Test
    fun removeMutedGroup_matchesNormalizedNameWithWhitespaceAndCase() = runTest {
        preferences.addMutedUnboundGroup(" 夜宵拼团群 ")

        // 屏蔽时的空白 / 内部空格 / 大小写差异，恢复监听仍应按归一化名命中移除。
        preferences.removeMutedUnboundGroup("夜宵 拼团群")

        assertThat(preferences.observeMutedUnboundGroups().first()).isEmpty()
        assertThat(preferences.isMutedUnboundGroup("夜宵拼团群")).isFalse()
    }

    @Test
    fun discardEvents_countPerGroupWithinWindow() = runTest {
        repeat(2) { preferences.recordUnboundGroupDiscard("夜宵拼团群") }
        preferences.recordUnboundGroupDiscard("甜品福利群")

        val counts = preferences.observeUnboundGroupDiscardCounts().first()
        assertThat(counts["夜宵拼团群"]).isEqualTo(2)
        assertThat(counts["甜品福利群"]).isEqualTo(1)
    }

    @Test
    fun discardEventsBeyondSevenDayWindow_areNotCounted() = runTest {
        preferences.recordUnboundGroupDiscard("夜宵拼团群")
        preferences.recordUnboundGroupDiscard("夜宵拼团群")

        clock.advanceByMillis(7 * DAY_MILLIS + 1)

        val counts = preferences.observeUnboundGroupDiscardCounts().first()
        assertThat(counts).doesNotContainKey("夜宵拼团群")
    }

    @Test
    fun discardEventsAtWindowBoundary_stillCounted() = runTest {
        preferences.recordUnboundGroupDiscard("夜宵拼团群")
        preferences.recordUnboundGroupDiscard("夜宵拼团群")

        clock.advanceByMillis(7 * DAY_MILLIS)

        val counts = preferences.observeUnboundGroupDiscardCounts().first()
        assertThat(counts["夜宵拼团群"]).isEqualTo(2)
    }
}
