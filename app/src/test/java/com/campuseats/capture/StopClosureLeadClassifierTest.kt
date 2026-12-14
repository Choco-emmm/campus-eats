package com.campuseats.capture

import com.campuseats.storage.CaptureLead
import com.campuseats.storage.CaptureLeadSource
import com.campuseats.storage.CaptureLeadStatus
import com.campuseats.storage.LeadSlot
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 停接线索分类口径（#193）：优先采信捕获时落库的命中类别（含本群专属停接短语），
 * 旧数据无类别字段时回退内置词表正文扫描；不新增持久化列。
 */
class StopClosureLeadClassifierTest {

    private fun lead(
        rawText: String?,
        hitKeyword: String? = null,
        hitOrigin: String? = null,
        hitCategory: String? = null,
    ) = CaptureLead(
        id = "lead-1",
        source = CaptureLeadSource.NOTIFICATION,
        rawText = rawText,
        imageUri = null,
        merchantId = null,
        candidateMerchantName = null,
        status = CaptureLeadStatus.PENDING,
        slots = emptyList<LeadSlot>(),
        hitKeyword = hitKeyword,
        hitOrigin = hitOrigin,
        hitCategory = hitCategory,
        createdAtEpochMillis = 1_760_000_000_000L,
        updatedAtEpochMillis = 1_760_000_000_000L,
    )

    @Test
    fun persistedGroupStopLead_isRecognizedWithPersistedKeyword() {
        // 本群专属停接短语：正文不含任何内置停接词，仍按落库类别判为停接线索。
        val groupStop = lead(
            rawText = "波波团餐：本轮停售",
            hitKeyword = "本轮停售",
            hitOrigin = "GROUP",
            hitCategory = "STOP",
        )

        assertThat(StopClosureLeadClassifier.isStopClosureLead(groupStop)).isTrue()
        assertThat(StopClosureLeadClassifier.hitStopKeyword(groupStop)).isEqualTo("本轮停售")
    }

    @Test
    fun futureCutoffAnnouncement_isNotStopClosureLead() {
        // 未来截单预告仍在接单：即使落库类别为 STOP，也不渲染成停接线索。
        val cutoff = lead(
            rawText = "波波团餐：明天上午 10:00 截团",
            hitKeyword = "截团",
            hitOrigin = "GLOBAL",
            hitCategory = "STOP",
        )

        assertThat(StopClosureLeadClassifier.isStopClosureLead(cutoff)).isFalse()
        assertThat(StopClosureLeadClassifier.hitStopKeyword(cutoff)).isNull()
    }

    @Test
    fun legacyLeadWithoutCategory_fallsBackToBuiltInScan() {
        // 旧数据 / 手工线索没有命中类别字段：回退内置词表正文扫描，行为与升级前一致。
        val legacy = lead(rawText = "波波团餐：现在停接")

        assertThat(StopClosureLeadClassifier.isStopClosureLead(legacy)).isTrue()
        assertThat(StopClosureLeadClassifier.hitStopKeyword(legacy)).isEqualTo("停接")
    }

    @Test
    fun persistedOpenLead_isNotTreatedAsStop() {
        val openLead = lead(
            rawText = "波波团餐：今天接龙下单",
            hitKeyword = "接龙",
            hitOrigin = "GROUP",
            hitCategory = "OPEN",
        )

        assertThat(StopClosureLeadClassifier.isStopClosureLead(openLead)).isFalse()
        assertThat(StopClosureLeadClassifier.hitStopKeyword(openLead)).isNull()
    }

    @Test
    fun countdownLead_isNotTreatedAsStop() {
        // 倒计时仍在接单，即使带内置截单词也不算明确停接。
        val countdown = lead(rawText = "波波团餐：还有 10 分钟截单")

        assertThat(StopClosureLeadClassifier.isStopClosureLead(countdown)).isFalse()
    }
}
