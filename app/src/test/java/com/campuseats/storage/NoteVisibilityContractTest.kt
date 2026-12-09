package com.campuseats.storage

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 备注 AI 可见性产品契约（ADR-0012）：标签文案与备注来源绑定，
 * 后续新增备注字段必须先归类到 [NoteKind] 再上线。
 */
class NoteVisibilityContractTest {

    @Test
    fun noteKind_bindsVisibilityAndLabel_tableDriven() {
        data class Row(
            val kind: NoteKind,
            val expectedVisibility: NoteVisibility,
            val expectedLabel: String,
        )
        val rows = listOf(
            Row(NoteKind.TASTE_SUPPLEMENT, NoteVisibility.SHARED_WITH_AI, "会发给 AI"),
            Row(NoteKind.TRACKED_ITEM_NOTE, NoteVisibility.SHARED_WITH_AI, "会发给 AI"),
            Row(NoteKind.MERCHANT_PRIVATE, NoteVisibility.LOCAL_ONLY, "只在本机"),
        )

        rows.forEach { row ->
            assertThat(row.kind.visibility).isEqualTo(row.expectedVisibility)
            assertThat(row.kind.visibility.label).isEqualTo(row.expectedLabel)
        }
    }
}
