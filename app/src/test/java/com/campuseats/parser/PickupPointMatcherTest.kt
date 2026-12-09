package com.campuseats.parser

import com.campuseats.storage.PickupPoint
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PickupPointMatcherTest {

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
    fun match_findsPointThroughNameOrAliasInGroupText() {
        val points = listOf(
            point("p-1", "三饭", listOf("三饭自提点")),
            point("p-2", "南门"),
        )

        val hits = PickupPointMatcher().match("三饭自提点门口取餐", points)

        assertThat(hits.map { it.point.id }).containsExactly("p-1")
        assertThat(hits.first().matchedAlias).isEqualTo("三饭自提点")
    }

    @Test
    fun match_returnsAllCandidatesWhenTextHitsMultiplePoints() {
        val points = listOf(
            point("p-1", "三饭"),
            point("p-2", "南门"),
        )

        val hits = PickupPointMatcher().match("三饭南门自提", points)

        assertThat(hits.map { it.point.id }).containsExactly("p-1", "p-2")
    }

    @Test
    fun match_isCaseAndSpaceInsensitive() {
        val points = listOf(point("p-1", "San Men", listOf("南门")))

        val hits = PickupPointMatcher().match("集合在 SAN MEN 门口", points)

        assertThat(hits.map { it.point.id }).containsExactly("p-1")
    }

    @Test
    fun match_returnsEmptyWhenNoAliasHits() {
        val points = listOf(point("p-1", "三饭"), point("p-2", "南门"))

        assertThat(PickupPointMatcher().match("教室楼下取餐", points)).isEmpty()
        assertThat(PickupPointMatcher().match("", points)).isEmpty()
        assertThat(PickupPointMatcher().match(null, points)).isEmpty()
    }

    @Test
    fun match_returnsEmptyForEmptyPointList() {
        assertThat(PickupPointMatcher().match("三饭南门自提", emptyList())).isEmpty()
    }
}
