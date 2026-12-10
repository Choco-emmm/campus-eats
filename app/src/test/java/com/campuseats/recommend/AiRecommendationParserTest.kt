package com.campuseats.recommend

import com.campuseats.storage.MerchantStance
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AiRecommendationParserTest {

    private val parser = AiRecommendationParser()

    private fun recalled(id: String, name: String, stance: MerchantStance = MerchantStance.TO_EXPLORE) =
        RecalledCandidate(
            profile = TestFixtures.merchantProfile(id = id, name = name, stance = stance),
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

    @Test
    fun parsesPlainJsonArray() {
        val candidates = listOf(recalled("m1", "麻辣香锅"))
        val codes = mapOf("M1" to "m1")

        val picks = parser.parse(
            """[{"code":"M1","slot":"FIT","reason":"想吃辣"}]""",
            codes,
            candidates,
        )

        assertThat(picks).hasSize(1)
        assertThat(picks.first().merchantId).isEqualTo("m1")
        assertThat(picks.first().slot).isEqualTo(RecommendSlot.FIT)
    }

    @Test
    fun stripsThinkBlockAndMarkdownFence() {
        val candidates = listOf(recalled("m1", "麻辣香锅"))
        val codes = mapOf("M1" to "m1")
        val raw = """
            <think>先排除重口。</think>
            ```json
            [{"code":"M1","slot":"SAFE","reason":"清淡"}]
            ```
        """.trimIndent()

        val picks = parser.parse(raw, codes, candidates)

        assertThat(picks).hasSize(1)
        assertThat(picks.first().reason).isEqualTo("清淡")
    }

    @Test
    fun stripsUnclosedThinkBlock() {
        val candidates = listOf(recalled("m1", "麻辣香锅"))
        val codes = mapOf("M1" to "m1")
        val raw = """
            [{"code":"M1","slot":"SAFE","reason":"清淡"}]
            <think>模型还在推理，思考块尚未闭合到结尾
        """.trimIndent()

        val picks = parser.parse(raw, codes, candidates)

        assertThat(picks).hasSize(1)
        assertThat(picks.first().reason).isEqualTo("清淡")
    }

    @Test
    fun unknownCodeIsDropped() {
        val candidates = listOf(recalled("m1", "麻辣香锅"))
        val codes = mapOf("M1" to "m1")

        val picks = parser.parse("""[{"code":"M99","slot":"SAFE","reason":"x"}]""", codes, candidates)

        assertThat(picks).isEmpty()
    }

    @Test
    fun avoidedMerchantIsDropped() {
        val candidates = listOf(recalled("m1", "避雷店", stance = MerchantStance.AVOID))
        val codes = mapOf("M1" to "m1")

        val picks = parser.parse("""[{"code":"M1","slot":"SAFE","reason":"x"}]""", codes, candidates)

        assertThat(picks).isEmpty()
    }

    @Test
    fun regexFallbackExtractsCodesFromMalformedBody() {
        val candidates = listOf(recalled("m1", "麻辣香锅"))
        val codes = mapOf("M1" to "m1")

        val picks = parser.parse("""{"code":"M1","reason":"回购"}""", codes, candidates)

        assertThat(picks).hasSize(1)
        assertThat(picks.first().merchantId).isEqualTo("m1")
    }
}
