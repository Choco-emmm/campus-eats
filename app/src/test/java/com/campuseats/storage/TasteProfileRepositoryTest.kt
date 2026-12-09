package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TasteProfileRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var repository: TasteProfileRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        repository = TasteProfileRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun emptyDatabase_returnsDefaultEmptyProfile() = runTest {
        val profile = repository.profile()
        assertThat(profile.userLocked.hardTaboos).isEmpty()
        assertThat(profile.userLocked.lockedLikes).isEmpty()
        assertThat(profile.userLocked.explorationLevel).isEqualTo(ExplorationLevel.BALANCED)
        assertThat(profile.aiInferred.inferredLikes).isEmpty()
        assertThat(profile.suppressedTags).isEmpty()
        assertThat(profile.previousAiSnapshot).isNull()
    }

    @Test
    fun updateUserLocked_persistsManualPreferencesAndBudget() = runTest {
        repository.updateUserLocked(
            UserLockedProfile(
                hardTaboos = listOf("香菜", "花生"),
                lockedLikes = listOf("清汤", "蒸菜"),
                explorationLevel = ExplorationLevel.ADVENTUROUS,
                budget = TasteBudget(
                    globalMaxCents = 2000,
                    slotOverrides = mapOf(MealSlot.LUNCH to 2500),
                ),
                note = "不吃太咸",
            ),
        )

        val profile = repository.profile()
        assertThat(profile.userLocked.hardTaboos).containsExactly("香菜", "花生")
        assertThat(profile.userLocked.lockedLikes).containsExactly("清汤", "蒸菜")
        assertThat(profile.userLocked.explorationLevel).isEqualTo(ExplorationLevel.ADVENTUROUS)
        assertThat(profile.userLocked.budget.globalMaxCents).isEqualTo(2000L)
        assertThat(profile.userLocked.budget.slotOverrides[MealSlot.LUNCH]).isEqualTo(2500L)
        assertThat(profile.userLocked.note).isEqualTo("不吃太咸")
    }

    @Test
    fun updateUserLocked_truncatesToCapacityAndDeduplicatesCaseInsensitively() = runTest {
        val taboos = listOf("香菜", "香菜", "Cilantro", "cilantro") +
            (1..21).map { "忌口$it" }
        repository.updateUserLocked(UserLockedProfile(hardTaboos = taboos))

        val saved = repository.profile().userLocked.hardTaboos
        assertThat(saved).hasSize(TasteProfile.MAX_HARD_TABOOS)
        assertThat(saved).contains("香菜")
        assertThat(saved.count { it.equals("cilantro", ignoreCase = true) }).isEqualTo(1)
    }

    @Test
    fun updateUserLocked_capsTemporaryStatusesAtFive() = runTest {
        val statuses = (1..6).map { TemporaryStatus("s-$it", "状态$it", expiresAtEpochMillis = null) }
        repository.updateUserLocked(UserLockedProfile(temporaryStatuses = statuses))

        assertThat(repository.profile().userLocked.temporaryStatuses).hasSize(5)
    }

    @Test
    fun temporaryStatuses_expireAfterConfiguredDaysAndManualRemovalPersists() = runTest {
        val now = clock.nowEpochMillis()
        val day = 86_400_000L
        repository.updateUserLocked(
            UserLockedProfile(
                temporaryStatuses = listOf(
                    TemporaryStatus("s-3", "忌辛辣", expiresAtEpochMillis = now + 3 * day),
                    TemporaryStatus("s-7", "最近减脂", expiresAtEpochMillis = now + 7 * day),
                    TemporaryStatus("s-14", "预算紧张", expiresAtEpochMillis = now + 14 * day),
                    TemporaryStatus("s-manual", "口腔溃疡", expiresAtEpochMillis = null),
                ),
            ),
        )

        assertThat(repository.activeStatuses(repository.profile()).map { it.id })
            .containsExactly("s-3", "s-7", "s-14", "s-manual")

        clock.advanceByMillis(3 * day + 1)
        assertThat(repository.activeStatuses(repository.profile()).map { it.id })
            .containsExactly("s-7", "s-14", "s-manual")

        clock.advanceByMillis(4 * day)
        assertThat(repository.activeStatuses(repository.profile()).map { it.id })
            .containsExactly("s-14", "s-manual")

        clock.advanceByMillis(7 * day)
        assertThat(repository.activeStatuses(repository.profile()).map { it.id })
            .containsExactly("s-manual")
    }

    @Test
    fun updateUserLocked_prunesExpiredStatusesOnPersist() = runTest {
        val now = clock.nowEpochMillis()
        val day = 86_400_000L
        repository.updateUserLocked(
            UserLockedProfile(
                temporaryStatuses = listOf(
                    TemporaryStatus("old", "减脂", expiresAtEpochMillis = now - day),
                    TemporaryStatus("fresh", "预算紧张", expiresAtEpochMillis = now + 7 * day),
                ),
            ),
        )

        assertThat(repository.profile().userLocked.temporaryStatuses.map { it.id })
            .containsExactly("fresh")
    }

    @Test
    fun replaceAiInferred_snapshotsPreviousVersionAndUndoRestoresIt() = runTest {
        repository.replaceAiInferred(
            AiInferredProfile(inferredLikes = listOf(AiInferredTag("米饭", 3, 1))),
        )
        repository.replaceAiInferred(
            AiInferredProfile(inferredLikes = listOf(AiInferredTag("粥", 4, 2))),
        )

        val afterSecond = repository.profile()
        assertThat(afterSecond.aiInferred.inferredLikes.map { it.tag }).containsExactly("粥")
        assertThat(afterSecond.previousAiSnapshot?.inferredLikes?.map { it.tag })
            .containsExactly("米饭")

        repository.undoAiInferred()
        val undone = repository.profile()
        assertThat(undone.aiInferred.inferredLikes.map { it.tag }).containsExactly("米饭")
        assertThat(undone.previousAiSnapshot).isNull()

        repository.undoAiInferred()
        assertThat(repository.profile().aiInferred.inferredLikes.map { it.tag })
            .containsExactly("米饭")
    }

    @Test
    fun resetAiInferred_clearsAiZoneButKeepsUserLocked() = runTest {
        repository.updateUserLocked(UserLockedProfile(hardTaboos = listOf("香菜")))
        repository.replaceAiInferred(AiInferredProfile(summary = "偏好清淡"))

        repository.resetAiInferred()

        val profile = repository.profile()
        assertThat(profile.userLocked.hardTaboos).containsExactly("香菜")
        assertThat(profile.aiInferred.inferredLikes).isEmpty()
        assertThat(profile.aiInferred.summary).isEmpty()
        assertThat(profile.previousAiSnapshot).isNull()
    }

    @Test
    fun resetUserLocked_clearsOnlyUserLockedAndKeepsAiZone() = runTest {
        repository.updateUserLocked(UserLockedProfile(hardTaboos = listOf("香菜")))
        repository.replaceAiInferred(AiInferredProfile(summary = "偏好清淡"))

        repository.resetUserLocked()

        val profile = repository.profile()
        assertThat(profile.userLocked.hardTaboos).isEmpty()
        assertThat(profile.aiInferred.summary).isEqualTo("偏好清淡")
    }

    @Test
    fun replaceAiInferred_truncatesTagsAndSummaryToCapacity() = runTest {
        val likes = (1..12).map { AiInferredTag("like$it", 1, 1) }
        val dislikes = (1..8).map { AiInferredTag("dislike$it", 1, 1) }

        repository.replaceAiInferred(
            AiInferredProfile(
                inferredLikes = likes,
                softDislikes = dislikes,
                summary = "很".repeat(80),
            ),
        )

        val saved = repository.profile().aiInferred
        assertThat(saved.inferredLikes).hasSize(TasteProfile.MAX_AI_LIKES)
        assertThat(saved.softDislikes).hasSize(TasteProfile.MAX_AI_DISLIKES)
        assertThat(saved.summary).hasLength(TasteProfile.MAX_AI_SUMMARY_LENGTH)
    }

    @Test
    fun dismissAiTag_movesItFromAiZoneIntoSuppressedListWithoutDuplicates() = runTest {
        repository.replaceAiInferred(
            AiInferredProfile(
                inferredLikes = listOf(AiInferredTag("香菜", 3, 1)),
                softDislikes = listOf(AiInferredTag("油腻", 2, 1)),
            ),
        )

        repository.dismissAiTag("香菜")
        repository.dismissAiTag("油腻")
        repository.dismissAiTag("香菜")

        val profile = repository.profile()
        assertThat(profile.aiInferred.inferredLikes).isEmpty()
        assertThat(profile.aiInferred.softDislikes).isEmpty()
        assertThat(profile.suppressedTags).containsExactly("香菜", "油腻")
    }

    @Test
    fun promoteAiTag_movesItFromAiZoneIntoLockedLikes() = runTest {
        repository.replaceAiInferred(
            AiInferredProfile(
                inferredLikes = listOf(AiInferredTag("清汤", 3, 1)),
                softDislikes = listOf(AiInferredTag("辛辣", 2, 1)),
            ),
        )

        repository.promoteAiTag("清汤")

        val profile = repository.profile()
        assertThat(profile.userLocked.lockedLikes).containsExactly("清汤")
        assertThat(profile.aiInferred.inferredLikes).isEmpty()
        assertThat(profile.aiInferred.softDislikes.map { it.tag }).containsExactly("辛辣")
    }

    @Test
    fun suppressedListEvictsOldestEntryBeyondCapacity() = runTest {
        repeat(TasteProfile.MAX_SUPPRESSED_TAGS + 1) { index ->
            repository.dismissAiTag("tag$index")
        }

        val suppressed = repository.profile().suppressedTags
        assertThat(suppressed).hasSize(TasteProfile.MAX_SUPPRESSED_TAGS)
        assertThat(suppressed).doesNotContain("tag0")
        assertThat(suppressed).contains("tag${TasteProfile.MAX_SUPPRESSED_TAGS}")
    }

    @Test
    fun restoreSuppressedTag_removesItFromSuppressedList() = runTest {
        repository.dismissAiTag("香菜")
        assertThat(repository.profile().suppressedTags).containsExactly("香菜")

        repository.restoreSuppressedTag("香菜")
        assertThat(repository.profile().suppressedTags).isEmpty()
    }

    @Test
    fun legacyLockedJson_unknownSlotKeyIsDroppedWithoutCrashing() {
        val legacyJson = """
            {
                "hardTaboos": ["香菜"],
                "lockedLikes": [],
                "temporaryStatuses": [],
                "explorationLevel": "BALANCED",
                "budget": {
                    "globalMaxCents": 3000,
                    "slotOverrides": {"LUNCH": 2500, "LEGACY_SLOT": 9999}
                },
                "note": ""
            }
        """.trimIndent()

        val locked = repository.decodeUserLocked(legacyJson)

        assertThat(locked.hardTaboos).containsExactly("香菜")
        assertThat(locked.budget.globalMaxCents).isEqualTo(3000L)
        assertThat(locked.budget.slotOverrides).isEqualTo(mapOf(MealSlot.LUNCH to 2500L))
    }
}
