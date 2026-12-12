package com.campuseats.core

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/**
 * 全局 AI 识图路径决策矩阵：策略为纯函数，四条链路共用同一套判定。
 */
class VisionRecognitionPolicyTest {

    private data class Case(
        val description: String,
        val mode: VisionMode,
        val configured: Boolean,
        val support: VisionSupport,
        val isOnline: Boolean,
        val expected: VisionDecision,
    )

    @Test
    fun decide_followsDecisionMatrix() {
        val cases = listOf(
            Case(
                "自动 + 已配置 + 支持 + 联网 → 直传，失败可回退离线",
                VisionMode.AUTO, configured = true, support = VisionSupport.SUPPORTED, isOnline = true,
                VisionDecision.DirectUpload(fallbackToOffline = true),
            ),
            Case(
                "自动 + 未配置 → 走离线 OCR",
                VisionMode.AUTO, configured = false, support = VisionSupport.SUPPORTED, isOnline = true,
                VisionDecision.OfflineOcr,
            ),
            Case(
                "自动 + 明确不支持 → 走离线 OCR",
                VisionMode.AUTO, configured = true, support = VisionSupport.NOT_SUPPORTED, isOnline = true,
                VisionDecision.OfflineOcr,
            ),
            Case(
                "自动 + 能力未知 → 不直传但仍可走本地规则，不禁用整条链路",
                VisionMode.AUTO, configured = true, support = VisionSupport.UNKNOWN, isOnline = true,
                VisionDecision.OfflineOcr,
            ),
            Case(
                "自动 + 离线 → 走离线 OCR",
                VisionMode.AUTO, configured = true, support = VisionSupport.SUPPORTED, isOnline = false,
                VisionDecision.OfflineOcr,
            ),
            Case(
                "仅本地 + 已配置支持联网 → 仍只走本地规则",
                VisionMode.OFFLINE_ONLY, configured = true, support = VisionSupport.SUPPORTED, isOnline = true,
                VisionDecision.OfflineOcr,
            ),
            Case(
                "仅本地 + 未配置 → 本地规则",
                VisionMode.OFFLINE_ONLY, configured = false, support = VisionSupport.NOT_SUPPORTED, isOnline = false,
                VisionDecision.OfflineOcr,
            ),
            Case(
                "仅 AI + 未配置 → 入口禁用，引导去配置",
                VisionMode.AI_ONLY, configured = false, support = VisionSupport.SUPPORTED, isOnline = true,
                VisionDecision.EntryDisabled(VisionEntryDisabledReason.NOT_CONFIGURED),
            ),
            Case(
                "仅 AI + 明确不支持 → 入口禁用",
                VisionMode.AI_ONLY, configured = true, support = VisionSupport.NOT_SUPPORTED, isOnline = true,
                VisionDecision.EntryDisabled(VisionEntryDisabledReason.NOT_SUPPORTED),
            ),
            Case(
                "仅 AI + 能力未知 → 不禁用，仍直接尝试直传图片",
                VisionMode.AI_ONLY, configured = true, support = VisionSupport.UNKNOWN, isOnline = true,
                VisionDecision.DirectUpload(fallbackToOffline = false),
            ),
            Case(
                "仅 AI + 已配置 + 支持 + 联网 → 直传，不跑本地规则",
                VisionMode.AI_ONLY, configured = true, support = VisionSupport.SUPPORTED, isOnline = true,
                VisionDecision.DirectUpload(fallbackToOffline = false),
            ),
            Case(
                "仅 AI + 离线 → 仍直传尝试，不静默回退本地规则",
                VisionMode.AI_ONLY, configured = true, support = VisionSupport.SUPPORTED, isOnline = false,
                VisionDecision.DirectUpload(fallbackToOffline = false),
            ),
        )

        cases.forEach { case ->
            val decision = VisionRecognitionPolicy.decide(
                mode = case.mode,
                configured = case.configured,
                support = case.support,
                isOnline = case.isOnline,
            )
            assertWithMessage(case.description).that(decision).isEqualTo(case.expected)
        }
    }

    @Test
    fun mode_labelsMatchUserVisibleTierNames() {
        assertThat(VisionMode.AUTO.label).isEqualTo("自动")
        assertThat(VisionMode.OFFLINE_ONLY.label).isEqualTo("仅本地")
        assertThat(VisionMode.AI_ONLY.label).isEqualTo("仅 AI")
    }
}
