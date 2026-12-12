package com.campuseats.capture

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ParseOriginTest {

    @Test
    fun aiOriginLabelsAsAiParse() {
        assertThat(ParseOrigin.ai().label).isEqualTo("AI 解析")
        assertThat(ParseOrigin.ai().kind).isEqualTo(ParseOriginKind.AI)
    }

    @Test
    fun localOriginWithReasonLabelsLocalRuleWithDegradationReason() {
        val origin = ParseOrigin.local(reason = "AI 不可用，已回退本地规则识别")

        assertThat(origin.kind).isEqualTo(ParseOriginKind.LOCAL_RULE)
        assertThat(origin.label).isEqualTo("本地规则（降级原因：AI 不可用，已回退本地规则识别）")
    }

    @Test
    fun localOriginWithoutReasonLabelsPlainLocalRule() {
        assertThat(ParseOrigin.local().label).isEqualTo("本地规则")
    }
}
