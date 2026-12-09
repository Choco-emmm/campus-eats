package com.campuseats.storage

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

/** 保质期到期日推算：月数按真实日历月推进，覆盖月末收敛边界。 */
class PantryExpiryDateTest {

    private fun epochDay(year: Int, month: Int, day: Int): Int =
        LocalDate.of(year, month, day).toEpochDay().toInt()

    @Test
    fun monthBased_leapYearFebruary_keepsLastDayOfFebruary() {
        val produced = epochDay(2024, 1, 31)
        val expiry = expiryFromProducedOn(produced, 1, shelfLifeInMonths = true)
        assertThat(expiry).isEqualTo(epochDay(2024, 2, 29))
    }

    @Test
    fun monthBased_nonLeapYearFebruary_keepsLastDayOfFebruary() {
        val produced = epochDay(2025, 1, 31)
        val expiry = expiryFromProducedOn(produced, 1, shelfLifeInMonths = true)
        assertThat(expiry).isEqualTo(epochDay(2025, 2, 28))
    }

    @Test
    fun monthBased_monthEnd_clampsToTargetMonthLastDay() {
        val produced = epochDay(2024, 3, 31)
        val expiry = expiryFromProducedOn(produced, 1, shelfLifeInMonths = true)
        assertThat(expiry).isEqualTo(epochDay(2024, 4, 30))
    }

    @Test
    fun monthBased_multiMonth_keepsSameDayWhenValid() {
        val produced = epochDay(2024, 1, 15)
        val expiry = expiryFromProducedOn(produced, 3, shelfLifeInMonths = true)
        assertThat(expiry).isEqualTo(epochDay(2024, 4, 15))
    }

    @Test
    fun dayLeverage_addsDaysDirectly() {
        val produced = epochDay(2024, 1, 30)
        val expiry = expiryFromProducedOn(produced, 7, shelfLifeInMonths = false)
        assertThat(expiry).isEqualTo(epochDay(2024, 2, 6))
    }
}
