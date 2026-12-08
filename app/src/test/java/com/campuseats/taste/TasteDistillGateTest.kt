package com.campuseats.taste

import com.campuseats.storage.AiInferredProfile
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TasteDistillGateTest {

    private val now = TestFixtures.DEFAULT_NOW_EPOCH_MILLIS
    private val day = 86_400_000L

    private fun ai(
        distilledRecordCount: Int = 0,
        lastDistilledAt: Long? = null,
    ) = AiInferredProfile(
        distilledRecordCount = distilledRecordCount,
        lastDistilledAtEpochMillis = lastDistilledAt,
    )

    @Test
    fun underTenRecords_isColdStartAndNeverEligible() {
        val gate = TasteDistillGate.evaluate(9, ai(), now)
        assertThat(gate.coldStart).isTrue()
        assertThat(gate.eligible).isFalse()
    }

    @Test
    fun firstDistillationWithTenOrMoreRecords_isEligibleByRecordCount() {
        val gate = TasteDistillGate.evaluate(10, ai(), now)
        assertThat(gate.coldStart).isFalse()
        assertThat(gate.eligible).isTrue()
        assertThat(gate.newSinceLastDistill).isEqualTo(10)
    }

    @Test
    fun recentDistillationWithFewNewRecords_isNotEligible() {
        val gate = TasteDistillGate.evaluate(10, ai(distilledRecordCount = 8, lastDistilledAt = now - day), now)
        assertThat(gate.newSinceLastDistill).isEqualTo(2)
        assertThat(gate.eligible).isFalse()
    }

    @Test
    fun threeNewRecordsAfterFourteenDays_isEligible() {
        val gate = TasteDistillGate.evaluate(10, ai(distilledRecordCount = 7, lastDistilledAt = now - 14 * day), now)
        assertThat(gate.newSinceLastDistill).isEqualTo(3)
        assertThat(gate.eligible).isTrue()
    }

    @Test
    fun threeNewRecordsBeforeFourteenDays_isNotEligible() {
        val gate = TasteDistillGate.evaluate(10, ai(distilledRecordCount = 7, lastDistilledAt = now - 13 * day), now)
        assertThat(gate.eligible).isFalse()
    }

    @Test
    fun eightNewRecordsQualifyRegardlessOfElapsedDays() {
        val gate = TasteDistillGate.evaluate(12, ai(distilledRecordCount = 4, lastDistilledAt = now - day), now)
        assertThat(gate.newSinceLastDistill).isEqualTo(8)
        assertThat(gate.eligible).isTrue()
    }
}
