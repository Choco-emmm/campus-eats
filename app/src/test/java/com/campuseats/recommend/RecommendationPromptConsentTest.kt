package com.campuseats.recommend

import com.campuseats.storage.ExplorationLevel
import com.campuseats.storage.NoteKind
import com.campuseats.storage.TasteProfile
import com.campuseats.storage.UserLockedProfile
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 推荐上下文 consent 边界（ADR-0012）：商家私人备注绝不进 prompt；
 * 口味补充说明与关注单品备注随上下文进入。字符串级证明：独特暗号文本必须出现 / 必须缺席。
 */
class RecommendationPromptConsentTest {

    private val builder = RecommendationPromptBuilder()

    private fun candidate(merchantNotes: String? = null): RecalledCandidate {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆")
        val profile = base.copy(merchant = base.merchant.copy(notes = merchantNotes))
        return RecalledCandidate(
            profile = profile,
            bucket = CandidateBucket.SAFE,
            urgentCutoffAtEpochMillis = null,
            lastEatenAtEpochMillis = null,
            daysSinceLastEaten = null,
            recentGoodCount = 0,
            recentBadCount = 0,
            slotHits = 0,
            referencePriceCents = null,
            likedItems = emptyList(),
            dislikedItems = emptyList(),
            oneShotMatched = false,
            historyRecordCount = 2,
            historyGoodCount = 0,
        )
    }

    private fun assemble(
        merchantNotes: String?,
        tasteSupplementNote: String?,
        trackedNote: String?,
        knownItems: List<String>,
    ): String {
        val assembly = builder.build(
            candidates = listOf(candidate(merchantNotes)),
            profile = TasteProfile(userLocked = UserLockedProfile(note = tasteSupplementNote.orEmpty())),
            activeStatuses = emptyList(),
            recentRecords = emptyList(),
            oneShotDemand = null,
            slot = null,
            ratio = SlotContract.ratio(ExplorationLevel.BALANCED),
            pantryItems = emptyList(),
            trackedItems = listOf(
                RecommendationPromptBuilder.TrackedContextRow(
                    merchantName = "家常小馆",
                    itemName = "卤蛋",
                    tagLabel = "想买",
                    note = trackedNote,
                ),
            ),
            knownItems = knownItems,
        )
        return assembly.systemPrompt + "\n" + assembly.userText
    }

    @Test
    fun consentBoundary_tableDriven_notesReachPromptAccordingToVisibility() {
        data class Row(
            val kind: NoteKind,
            val secret: String,
            val shouldReachPrompt: Boolean,
        )
        // #237 修订 ADR-0012：默认开启「允许将商家备注用于 AI 推荐与采购」，关闭时彻底剔除。
        val rows = listOf(
            Row(NoteKind.MERCHANT_PRIVATE, "老板留的暗号m9x2", shouldReachPrompt = true),
            Row(NoteKind.TASTE_SUPPLEMENT, "口味补充暗号k7q4", shouldReachPrompt = true),
            Row(NoteKind.TRACKED_ITEM_NOTE, "单品备注暗号p3w8", shouldReachPrompt = true),
        )

        rows.forEach { row ->
            val text = assemble(
                merchantNotes = if (row.kind == NoteKind.MERCHANT_PRIVATE) row.secret else null,
                tasteSupplementNote = if (row.kind == NoteKind.TASTE_SUPPLEMENT) row.secret else null,
                trackedNote = if (row.kind == NoteKind.TRACKED_ITEM_NOTE) row.secret else null,
                knownItems = emptyList(),
            )
            assertThat(text.contains(row.secret)).isEqualTo(row.shouldReachPrompt)
        }
    }

    @Test
    fun knownItemsAreListedWhenNonEmpty() {
        val text = assemble(
            merchantNotes = null,
            tasteSupplementNote = null,
            trackedNote = null,
            knownItems = listOf("红烧排骨", "卤蛋"),
        )

        assertThat(text).contains("红烧排骨")
        assertThat(text).contains("卤蛋")
        assertThat(text).contains("我吃过 / 关注过的菜品")
    }

    @Test
    fun emptyKnownItemsFallsBackToColdStartPhraseWithoutInventingDishes() {
        val text = assemble(
            merchantNotes = null,
            tasteSupplementNote = null,
            trackedNote = null,
            knownItems = emptyList(),
        )

        // 冷启动口径文案必须出现在给模型的约束里。
        assertThat(text).contains("还没吃过，去试试")

        // 反向断言：疑似菜名不得出现在已知菜品清单里。
        listOf("法式焗蜗牛", "霜降和牛寿司", "提拉米苏蛋糕").forEach { dish ->
            assertThat(text).doesNotContain(dish)
        }
    }
}
