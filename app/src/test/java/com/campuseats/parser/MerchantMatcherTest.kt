package com.campuseats.parser

import com.campuseats.storage.MerchantMatchTier
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MerchantMatcherTest {

    private val matcher = MerchantMatcher()
    private val now = 1_760_000_000_000L

    private fun profile(
        id: String,
        name: String,
        aliases: List<String> = emptyList(),
        rawTarget: String = "campus-eats://group/$id",
    ) = MerchantProfile(
        merchant = Merchant(
            id = id,
            name = name,
            aliases = aliases,
            supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
            stance = MerchantStance.TO_EXPLORE,
            noteUrl = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        ),
        channels = listOf(
            ChannelEntry(
                id = "c-$id",
                merchantId = id,
                platform = ChannelPlatform.WECHAT_GROUP,
                label = "群接龙",
                rawTarget = rawTarget,
                isPreferred = true,
                createdAtEpochMillis = now,
            )
        ),
        groups = emptyList(),
    )

    @Test
    fun tierOne_channelTargetBindsExactEntry() {
        val target = profile("m-a", "甜品商家A")

        val match = matcher.match(null, "campus-eats://group/m-a", listOf(target))

        assertThat(match?.tier).isEqualTo(MerchantMatchTier.CHANNEL_BINDING)
        assertThat(match?.autoPromotable).isTrue()
        assertThat(match?.profile?.merchant?.id).isEqualTo("m-a")
    }

    @Test
    fun tierTwo_cleanedBranchSuffixHitsBaseName() {
        val target = profile("m-a", "甜品商家A")

        val match = matcher.match("甜品商家A(大学城店)", null, listOf(target))

        assertThat(match?.tier).isEqualTo(MerchantMatchTier.NAME_ALIAS)
        assertThat(match?.autoPromotable).isTrue()
    }

    @Test
    fun tierTwo_hitsConfiguredAlias() {
        val target = profile("m-b", "面包商家B", aliases = listOf("栗子泥面包团"))

        val match = matcher.match("栗子泥面包团", null, listOf(target))

        assertThat(match?.tier).isEqualTo(MerchantMatchTier.NAME_ALIAS)
    }

    @Test
    fun tierThree_fuzzyMatchIsNeverAutoPromotable() {
        val target = profile("m-c", "栗子泥面包")

        val match = matcher.match("栗子泥面包团", null, listOf(target))

        assertThat(match?.tier).isEqualTo(MerchantMatchTier.FUZZY)
        assertThat(match?.autoPromotable).isFalse()
    }

    @Test
    fun unmatchedReturnsNullAndFuzzyCandidatesListSeparately() {
        val target = profile("m-d", "完全不相关的店名")

        assertThat(matcher.match("另一家毫无关系", null, listOf(target))).isNull()
        assertThat(matcher.fuzzyCandidates("栗子泥面包", listOf(target))).isEmpty()
    }

    @Test
    fun tierOneBeatsNameAndFuzzy() {
        val channelOnly = profile("m-e", "面包商家E", rawTarget = "group-xyz")
        val nameLike = profile("m-f", "面包商家E")

        val match = matcher.match("面包商家E", "group-xyz", listOf(channelOnly, nameLike))

        assertThat(match?.profile?.merchant?.id).isEqualTo("m-e")
        assertThat(match?.tier).isEqualTo(MerchantMatchTier.CHANNEL_BINDING)
    }
}
