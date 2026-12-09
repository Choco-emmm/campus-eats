package com.campuseats.purchase

import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TrackedItem
import com.campuseats.storage.TrackedItemTag
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PurchaseAdviceParserTest {

    private val now = 1_760_000_000_000L

    private fun activity(
        id: String,
        merchantId: String,
        mode: GroupBuyActivityMode,
        summary: String,
    ) = GroupBuyActivity(
        id = id,
        merchantId = merchantId,
        activityMode = mode,
        channelEntryId = null,
        openAtEpochMillis = null,
        cutoffAtEpochMillis = null,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = null,
        summary = summary,
        isClosed = false,
        disposition = GroupBuyDisposition.PENDING,
        manuallyEdited = false,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    private fun tracked(id: String, merchantId: String, tag: TrackedItemTag) = TrackedItem(
        id = id,
        merchantId = merchantId,
        itemName = "单品 $id",
        tag = tag,
        targetPriceNote = null,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    private fun context() = AdviceContext(
        eligibleMerchants = listOf(
            TestFixtures.merchantProfile(
                id = "m1",
                name = "坚果铺",
                supplyMode = SupplyMode.RETAIL_BRAND,
                stance = MerchantStance.TO_EXPLORE,
            ),
            TestFixtures.merchantProfile(
                id = "m2",
                name = "避雷店",
                supplyMode = SupplyMode.RETAIL_BRAND,
                stance = MerchantStance.AVOID,
            ),
            TestFixtures.merchantProfile(
                id = "m3",
                name = "归档店",
                supplyMode = SupplyMode.RETAIL_BRAND,
                stance = MerchantStance.TO_EXPLORE,
                isArchived = true,
            ),
        ),
        trackedItems = listOf(
            tracked("t1", "m1", TrackedItemTag.WANT_TO_TRY),
            tracked("t2", "m1", TrackedItemTag.AVOID),
        ),
        activities = listOf(
            activity("a1", "m1", GroupBuyActivityMode.ONLINE_GROUP_BUY, "线上团购"),
            activity("a2", "m1", GroupBuyActivityMode.CAMPUS_GROUP_MEAL, "校园团餐"),
            activity("a3", "m2", GroupBuyActivityMode.ONLINE_GROUP_BUY, "避雷店团购"),
            activity("a4", "m3", GroupBuyActivityMode.ONLINE_GROUP_BUY, "归档店团购"),
        ),
        pantryItems = emptyList(),
        snapshot = com.campuseats.storage.PantrySpaceSnapshot(zones = emptyList(), inflightOrders = emptyList()),
        profile = com.campuseats.storage.TasteProfile(),
        activeStatuses = emptyList(),
        records = emptyList(),
        oneShotDemand = null,
    )

    @Test
    fun dropsUnknownActivityCampusActivityAndUnknownVerdict() {
        val parser = PurchaseAdviceParser()
        val content = """
            {"summary":"总览",
            "groupBuyDecisions":[
              {"activityId":"missing","verdict":"RECOMMEND","reason":"x"},
              {"activityId":"a2","verdict":"RECOMMEND","reason":"x"},
              {"activityId":"a1","verdict":"MAYBE","reason":"x"},
              {"activityId":"a1","verdict":"SKIP","reason":""},
              {"activityId":"a1","verdict":"WATCH","reason":"观望一下"}
            ],
            "purchaseSuggestions":[],
            "openInspirations":[]}
        """.trimIndent()

        val parsed = parser.parse(content, context())

        assertThat(parsed).isNotNull()
        assertThat(parsed!!.decisions).hasSize(1)
        assertThat(parsed.decisions.first().activityId).isEqualTo("a1")
        assertThat(parsed.decisions.first().verdict).isEqualTo(PurchaseVerdict.WATCH)
    }

    @Test
    fun dropsAvoidedMerchantAndAvoidTrackedItem() {
        val parser = PurchaseAdviceParser()
        val content = """
            {"summary":"总览","groupBuyDecisions":[],
            "purchaseSuggestions":[
              {"merchantId":"m2","reason":"避雷店也推"},
              {"merchantId":"m1","trackedItemId":"t2","reason":"单品避雷"},
              {"merchantId":"m1","trackedItemId":"missing","reason":"不存在单品"},
              {"merchantId":"m1","trackedItemId":"t1","reason":"想买回购"}
            ],
            "openInspirations":[]}
        """.trimIndent()

        val parsed = parser.parse(content, context())

        assertThat(parsed!!.suggestions).hasSize(1)
        val suggestion = parsed.suggestions.first()
        assertThat(suggestion.merchantId).isEqualTo("m1")
        assertThat(suggestion.trackedItemId).isEqualTo("t1")
    }

    @Test
    fun dropsDecisionsFromAvoidedOrArchivedMerchants() {
        val parser = PurchaseAdviceParser()
        val content = """
            {"summary":"总览","groupBuyDecisions":[
              {"activityId":"a3","verdict":"RECOMMEND","reason":"避雷店也推"},
              {"activityId":"a4","verdict":"RECOMMEND","reason":"归档店也推"},
              {"activityId":"a1","verdict":"WATCH","reason":"观望一下"}
            ],"purchaseSuggestions":[],"openInspirations":[]}
        """.trimIndent()

        val parsed = parser.parse(content, context())

        assertThat(parsed!!.decisions).hasSize(1)
        assertThat(parsed.decisions.first().activityId).isEqualTo("a1")
    }

    @Test
    fun inspirationsStripUrlsAndPricesAndAreTaggedAsOutside() {
        val parser = PurchaseAdviceParser()
        val content = """
            {"summary":"总览","groupBuyDecisions":[],"purchaseSuggestions":[],
            "openInspirations":[
              {"label":"坚果礼包 https://example.com/gift 只要 29.9 元","reason":"参考 https://taobao.com 价格 39 块"},
              {"label":"燕麦","reason":"常备"},
              {"label":"第三灵感","reason":"超出两条上限"}
            ]}
        """.trimIndent()

        val parsed = parser.parse(content, context())

        assertThat(parsed!!.inspirations).hasSize(2)
        val first = parsed.inspirations.first()
        assertThat(first.label).doesNotContain("http")
        assertThat(first.label).doesNotContain("29.9")
        assertThat(first.reason).doesNotContain("http")
        assertThat(first.reason).doesNotContain("39")
        assertThat(parsed.inspirations.last().label).isEqualTo("燕麦")
    }

    @Test
    fun unparseableEnvelopeReturnsNull() {
        val parser = PurchaseAdviceParser()
        assertThat(parser.parse("不是 JSON", context())).isNull()
    }
}
