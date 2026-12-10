package com.campuseats.storage

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * 出摊节奏与当日在场派生状态纯函数表驱动测试（#209 接缝 1）。
 * 判定不读系统时钟：今天日期由调用方注入 epochDay；跨日按 epochDay 严格相等比较。
 */
class MerchantScheduleTest {

    private val todayEpochDay = 20000

    @Test
    fun `resolveOnSiteState table-driven maps schedule and mark to eligible state`() {
        val cases = listOf(
            Case(
                schedule = MerchantSchedule.PERMANENT,
                marked = null,
                expected = OnSiteState.PERMANENT,
                eligible = true,
            ),
            Case(
                schedule = MerchantSchedule.PERMANENT,
                marked = todayEpochDay,
                expected = OnSiteState.PERMANENT,
                eligible = true,
            ),
            Case(
                schedule = MerchantSchedule.TEMPORARY,
                marked = null,
                expected = OnSiteState.NOT_ON_SITE,
                eligible = false,
            ),
            Case(
                schedule = MerchantSchedule.TEMPORARY,
                marked = todayEpochDay,
                expected = OnSiteState.ON_SITE,
                eligible = true,
            ),
            Case(
                schedule = MerchantSchedule.TEMPORARY,
                marked = todayEpochDay - 1,
                expected = OnSiteState.CLOSED,
                eligible = false,
            ),
            Case(
                schedule = MerchantSchedule.TEMPORARY,
                marked = todayEpochDay + 1,
                expected = OnSiteState.NOT_ON_SITE,
                eligible = false,
            ),
        )

        cases.forEach { case ->
            val state = resolveOnSiteState(case.schedule, case.marked, todayEpochDay)
            assertThat(state).isEqualTo(case.expected)
            assertThat(state.isEligibleForDailyPool()).isEqualTo(case.eligible)
        }
    }

    @Test
    fun `merchant eligibility delegates to resolved on-site state`() {
        fun merchant(schedule: MerchantSchedule, marked: Int?) = Merchant(
            id = "m-1",
            name = "节奏店",
            aliases = emptyList(),
            supplyMode = SupplyMode.DELIVERY,
            stance = MerchantStance.TO_EXPLORE,
            noteUrl = null,
            schedule = schedule,
            openOnEpochDay = marked,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = 0,
            updatedAtEpochMillis = 0,
        )

        val permanent = merchant(MerchantSchedule.PERMANENT, null)
        val openToday = merchant(MerchantSchedule.TEMPORARY, todayEpochDay)
        val offToday = merchant(MerchantSchedule.TEMPORARY, null)
        val stale = merchant(MerchantSchedule.TEMPORARY, todayEpochDay - 1)

        assertThat(permanent.isEligibleForDailyPool(todayEpochDay)).isTrue()
        assertThat(openToday.isEligibleForDailyPool(todayEpochDay)).isTrue()
        assertThat(offToday.isEligibleForDailyPool(todayEpochDay)).isFalse()
        assertThat(stale.isEligibleForDailyPool(todayEpochDay)).isFalse()
        // 跨日：昨天标记的临时商家今天自动退出候选池。
        assertThat(openToday.isEligibleForDailyPool(todayEpochDay + 1)).isFalse()
    }

    @Test
    fun `fromCode roundtrips known codes and throws on unknown`() {
        MerchantSchedule.entries.forEach { option ->
            assertThat(MerchantSchedule.fromCode(option.code)).isEqualTo(option)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MerchantSchedule.fromCode("NOT_A_SCHEDULE")
        }
    }

    private data class Case(
        val schedule: MerchantSchedule,
        val marked: Int?,
        val expected: OnSiteState,
        val eligible: Boolean,
    )
}
