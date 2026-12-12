package com.campuseats.parser

import com.campuseats.storage.TimeSource
import com.campuseats.storage.isManuallyLocked
import com.campuseats.storage.mergeTimeSource
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TimeCandidateResolverTest {

    private fun candidate(minutes: Int, raw: String = "候选") =
        TimeCandidate(epochMillis = minutes.toLong(), rawText = raw)

    @Test
    fun emptyCandidates_resolvesEmptyWithoutFilling() {
        val decision = TimeCandidateResolver.resolve(emptyList())

        assertThat(decision).isEqualTo(SlotDecision.Empty)
    }

    @Test
    fun singleCandidate_autoFillsThatCandidate() {
        val decision = TimeCandidateResolver.resolve(listOf(candidate(11 * 60, "11:30")))

        assertThat(decision).isInstanceOf(SlotDecision.AutoFill::class.java)
        assertThat((decision as SlotDecision.AutoFill).candidate.epochMillis)
            .isEqualTo(11 * 60L)
    }

    @Test
    fun multipleCandidates_raiseSuggestionsAndDoNotAutoPersist() {
        val candidates = listOf(candidate(11 * 60, "11:30"), candidate(12 * 30, "12:30"))

        val decision = TimeCandidateResolver.resolve(candidates)

        assertThat(decision).isInstanceOf(SlotDecision.Suggest::class.java)
        assertThat((decision as SlotDecision.Suggest).candidates).hasSize(2)
    }

    @Test
    fun singleCandidate_autoFillKeepsRawSourceFragment() {
        val decision = TimeCandidateResolver.resolve(listOf(candidate(11 * 60, "11:10-11:50 取餐")))

        val auto = decision as SlotDecision.AutoFill
        assertThat(auto.candidate.rawText).isEqualTo("11:10-11:50 取餐")
    }

    @Test
    fun multipleCandidates_suggestKeepsEveryRawSourceFragment() {
        val decision = TimeCandidateResolver.resolve(
            listOf(candidate(11 * 60, "12.11 午餐"), candidate(12 * 60, "12.12 午餐")),
        )

        val suggest = decision as SlotDecision.Suggest
        assertThat(suggest.candidates.map { it.rawText })
            .containsExactly("12.11 午餐", "12.12 午餐")
    }

    private data class SourceMergeCase(
        val current: TimeSource,
        val incoming: TimeSource,
        val expected: TimeSource,
        val locked: Boolean,
    )

    @Test
    fun timeSourceMerge_tableDriven_overwriteAndUpgradeRules() {
        val cases = listOf(
            // 当前来源, 传入来源, 合并结果, 是否人工锁定
            SourceMergeCase(TimeSource.MANUAL, TimeSource.AI, TimeSource.MANUAL, true),
            SourceMergeCase(TimeSource.MANUAL, TimeSource.LOCAL_RULE, TimeSource.MANUAL, true),
            SourceMergeCase(TimeSource.MANUAL, TimeSource.HISTORY, TimeSource.MANUAL, true),
            SourceMergeCase(TimeSource.LOCAL_RULE, TimeSource.AI, TimeSource.LOCAL_RULE, false),
            SourceMergeCase(TimeSource.AI, TimeSource.LOCAL_RULE, TimeSource.LOCAL_RULE, false),
            SourceMergeCase(TimeSource.HISTORY, TimeSource.AI, TimeSource.AI, false),
            SourceMergeCase(TimeSource.ESTIMATE, TimeSource.HISTORY, TimeSource.HISTORY, false),
            SourceMergeCase(TimeSource.AI, TimeSource.AI, TimeSource.AI, false),
            SourceMergeCase(TimeSource.ESTIMATE, TimeSource.ESTIMATE, TimeSource.ESTIMATE, false),
        )

        cases.forEach { case ->
            assertThat(mergeTimeSource(case.current, case.incoming)).isEqualTo(case.expected)
            assertThat(case.current.isManuallyLocked()).isEqualTo(case.locked)
        }
    }

    @Test
    fun timeSourceFromName_legacyAndUnknownFallBackToManual() {
        assertThat(TimeSource.fromName(null)).isEqualTo(TimeSource.MANUAL)
        assertThat(TimeSource.fromName("HISTORY")).isEqualTo(TimeSource.HISTORY)
        assertThat(TimeSource.fromName("BOGUS")).isEqualTo(TimeSource.MANUAL)
    }
}
