package com.campuseats.storage

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 票 #124：活动摘要 / 备注长度、线上团购履约文案与缺失截单时间的兜底文案。
 */
class GroupBuyActivityPolishTest {

    private val now: Long = 1_760_000_000_000L

    private fun order(
        id: String,
        courier: CourierType? = null,
        origin: String? = null,
    ) = GroupBuyOrder(
        id = id,
        activityId = "a-1",
        items = emptyList(),
        totalPaidCents = null,
        totalManuallyOverridden = false,
        shipDateEpochDay = null,
        courier = courier,
        origin = origin,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    private fun activity(
        mode: GroupBuyActivityMode,
        cutoffAt: Long? = null,
        pickupAt: Long? = null,
        orders: List<GroupBuyOrder> = emptyList(),
    ): Pair<GroupBuyActivity, List<GroupBuyOrder>> {
        val activity = GroupBuyActivity(
            id = "a-1",
            merchantId = "m-1",
            activityMode = mode,
            channelEntryId = null,
            openAtEpochMillis = null,
            cutoffAtEpochMillis = cutoffAt,
            cutoffIsEstimated = false,
            pickupAtEpochMillis = pickupAt,
            summary = "",
            isClosed = false,
            disposition = GroupBuyDisposition.PENDING,
            manuallyEdited = true,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        return activity to orders
    }

    @Test
    fun summary_length_fitsUpTo240AndFlagsBeyond() {
        val cases = listOf(
            "" to true,
            "双拼 13.8 元" to true,
            "一".repeat(240) to true,
            "一".repeat(241) to false,
            "  两边空白  " to true,
        )
        cases.forEach { (text, fits) ->
            assertThat(ActivitySummary.fits(text)).isEqualTo(fits)
            assertThat(ActivitySummary.isTooLong(text)).isEqualTo(!fits)
        }
        assertThat(ActivitySummary.MAX_LENGTH).isEqualTo(240)
    }

    @Test
    fun fulfillmentLabel_campusMealKeepsPickupCopy() {
        val (activity, orders) = activity(GroupBuyActivityMode.CAMPUS_GROUP_MEAL, pickupAt = now)
        assertThat(activity.fulfillmentLabel(orders)).isEqualTo("到点自提")
    }

    @Test
    fun fulfillmentLabel_onlineCourierOrderIsDelivery() {
        val (activity, orders) = activity(
            GroupBuyActivityMode.ONLINE_GROUP_BUY,
            orders = listOf(order("o-1", courier = CourierType.SF_STANDARD_JD, origin = "杭州")),
        )
        assertThat(activity.fulfillmentLabel(orders)).isEqualTo("快递派送")
    }

    @Test
    fun fulfillmentLabel_onlinePickupWithoutCourierIsSelfPickup() {
        val (activity, orders) = activity(
            GroupBuyActivityMode.ONLINE_GROUP_BUY,
            pickupAt = now,
            orders = listOf(order("o-1", courier = null, origin = null)),
        )
        assertThat(activity.fulfillmentLabel(orders)).isEqualTo("自提")
    }

    @Test
    fun fulfillmentLabel_onlineWithoutEvidenceIsOther() {
        val (activity, orders) = activity(GroupBuyActivityMode.ONLINE_GROUP_BUY)
        assertThat(activity.fulfillmentLabel(orders)).isEqualTo("其他")
    }

    @Test
    fun unknownCutoffLabelIsGroupNoticeCopy() {
        assertThat(GroupBuyTimes.CUTOFF_UNKNOWN_LABEL).isEqualTo("截单以群通知为准")
    }
}
