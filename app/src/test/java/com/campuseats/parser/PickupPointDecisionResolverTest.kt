package com.campuseats.parser

import com.campuseats.storage.PickupPoint
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PickupPointDecisionResolverTest {

    private fun point(id: String, name: String, aliases: List<String> = emptyList()) =
        PickupPoint(
            id = id,
            name = name,
            aliases = aliases,
            sortOrder = 0,
            createdAtEpochMillis = 1L,
            updatedAtEpochMillis = 1L,
        )

    @Test
    fun uniqueMatch_autoFillsPointAndKeepsRaw() {
        val points = listOf(point("p-1", "三饭", listOf("三饭自提点")), point("p-2", "南门"))

        val decision = PickupDecisionResolver.resolve("三饭自提点门口取餐", points)

        assertThat(decision).isInstanceOf(PickupDecision.AutoFill::class.java)
        assertThat((decision as PickupDecision.AutoFill).match.point.id).isEqualTo("p-1")
    }

    @Test
    fun multipleHits_raiseSuggestionChipsWithoutAutoPick() {
        val points = listOf(point("p-1", "三饭"), point("p-2", "南门"))

        val decision = PickupDecisionResolver.resolve("三饭南门自提", points)

        assertThat(decision).isInstanceOf(PickupDecision.Suggest::class.java)
        assertThat((decision as PickupDecision.Suggest).matches).hasSize(2)
    }

    @Test
    fun zeroHit_keepsRawTextAndMarksUnmatched() {
        val points = listOf(point("p-1", "三饭"), point("p-2", "南门"))

        val decision = PickupDecisionResolver.resolve("教室楼下取餐", points)

        assertThat(decision).isInstanceOf(PickupDecision.Unmatched::class.java)
        assertThat((decision as PickupDecision.Unmatched).rawText).isEqualTo("教室楼下取餐")
    }

    @Test
    fun blankOrNullRaw_resolvesUnmatchedWithEmptyRaw() {
        val points = listOf(point("p-1", "三饭"))

        assertThat(PickupDecisionResolver.resolve(null, points))
            .isInstanceOf(PickupDecision.Unmatched::class.java)
        assertThat(PickupDecisionResolver.resolve("   ", points))
            .isInstanceOf(PickupDecision.Unmatched::class.java)
    }
}
