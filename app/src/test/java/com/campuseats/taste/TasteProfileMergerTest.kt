package com.campuseats.taste

import com.campuseats.storage.AiInferredProfile
import com.campuseats.storage.AiInferredTag
import com.campuseats.storage.TasteProfile
import com.campuseats.storage.UserLockedProfile
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TasteProfileMergerTest {

    private val now = TestFixtures.DEFAULT_NOW_EPOCH_MILLIS
    private val day = 86_400_000L
    private val merger = TasteProfileMerger()

    private fun profile(
        likes: List<AiInferredTag> = emptyList(),
        dislikes: List<AiInferredTag> = emptyList(),
        suppressed: List<String> = emptyList(),
        taboos: List<String> = emptyList(),
    ) = TasteProfile(
        userLocked = UserLockedProfile(hardTaboos = taboos),
        aiInferred = AiInferredProfile(inferredLikes = likes, softDislikes = dislikes),
        suppressedTags = suppressed,
    )

    @Test
    fun suppressedTagsAreHardBlockedAndNeverResurrect() {
        val current = profile(suppressed = listOf("香菜"))
        val candidate = AiInferredProfile(
            inferredLikes = listOf(AiInferredTag("香菜", 5, now)),
        )

        val merged = merger.merge(candidate, current, now)

        assertThat(merged.inferredLikes.map { it.tag }).doesNotContain("香菜")
    }

    @Test
    fun tagsConflictingWithHardTaboosAreRemoved() {
        val current = profile(taboos = listOf("花生"))
        val candidate = AiInferredProfile(
            inferredLikes = listOf(
                AiInferredTag("花生", 3, now),
                AiInferredTag("含花生酱", 3, now),
                AiInferredTag("清汤", 3, now),
            ),
        )

        val merged = merger.merge(candidate, current, now)

        assertThat(merged.inferredLikes.map { it.tag }).containsExactly("清汤")
    }

    @Test
    fun singleCharTabooOnlyMatchesExactTagAndDoesNotBlockSubstring() {
        val current = profile(taboos = listOf("辣"))
        val candidate = AiInferredProfile(
            inferredLikes = listOf(
                AiInferredTag("辣子鸡", 3, now),
                AiInferredTag("糖醋排骨", 3, now),
                AiInferredTag("辣", 3, now),
            ),
        )

        val merged = merger.merge(candidate, current, now)

        assertThat(merged.inferredLikes.map { it.tag })
            .containsExactly("辣子鸡", "糖醋排骨")
    }

    @Test
    fun multiCharTabooStillMatchesSubstring() {
        val current = profile(taboos = listOf("香菜"))
        val candidate = AiInferredProfile(
            inferredLikes = listOf(
                AiInferredTag("香菜牛肉", 3, now),
                AiInferredTag("牛肉", 3, now),
            ),
        )

        val merged = merger.merge(candidate, current, now)

        assertThat(merged.inferredLikes.map { it.tag }).containsExactly("牛肉")
    }

    @Test
    fun newTagNeedsAtLeastTwoCrossRecordEvidence() {
        val current = profile()
        val candidate = AiInferredProfile(
            inferredLikes = listOf(
                AiInferredTag("证据不足", evidenceCount = 1, lastSeenEpochMillis = now),
                AiInferredTag("证据充分", evidenceCount = 2, lastSeenEpochMillis = now),
            ),
        )

        val merged = merger.merge(candidate, current, now)

        assertThat(merged.inferredLikes.map { it.tag }).containsExactly("证据充分")
    }

    @Test
    fun staleExistingTagsWithoutFreshEvidenceDecayAfterNinetyDays() {
        val current = profile(
            likes = listOf(
                AiInferredTag("陈旧偏好", evidenceCount = 3, lastSeenEpochMillis = now - 91 * day),
                AiInferredTag("近期偏好", evidenceCount = 3, lastSeenEpochMillis = now - 10 * day),
            ),
        )
        val candidate = AiInferredProfile()

        val merged = merger.merge(candidate, current, now)

        assertThat(merged.inferredLikes.map { it.tag }).containsExactly("近期偏好")
    }

    @Test
    fun reaffirmedStaleTagRefreshesSeenTimestamp() {
        val current = profile(
            likes = listOf(AiInferredTag("回锅偏好", 3, now - 91 * day)),
        )
        val candidate = AiInferredProfile(
            inferredLikes = listOf(AiInferredTag("回锅偏好", 4, now)),
        )

        val merged = merger.merge(candidate, current, now)

        assertThat(merged.inferredLikes.map { it.tag }).containsExactly("回锅偏好")
        assertThat(merged.inferredLikes.first().lastSeenEpochMillis).isEqualTo(now)
    }

    @Test
    fun resultIsHardTruncatedToCapacity() {
        val current = profile()
        val manyLikes = (1..12).map { AiInferredTag("偏好$it", 2, now) }
        val manyDislikes = (1..8).map { AiInferredTag("避雷$it", 2, now) }

        val merged = merger.merge(
            AiInferredProfile(inferredLikes = manyLikes, softDislikes = manyDislikes),
            current,
            now,
        )

        assertThat(merged.inferredLikes).hasSize(TasteProfile.MAX_AI_LIKES)
        assertThat(merged.softDislikes).hasSize(TasteProfile.MAX_AI_DISLIKES)
    }
}
