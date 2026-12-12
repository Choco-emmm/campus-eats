package com.campuseats.parser

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PrivateNoteGuardTest {

    @Test
    fun strip_removesKnownPrivateNoteSnippetFromOutboundText() {
        val raw = "商家：酷奇KUQI｜备注：这家老板好说话，上次少给了酱；招牌：酷奇烧腊饭"

        val result = PrivateNoteGuard.strip(raw, listOf("这家老板好说话，上次少给了酱"))

        assertThat(result).doesNotContain("这家老板好说话")
        assertThat(result).doesNotContain("少给了酱")
        assertThat(result).contains("酷奇KUQI")
        assertThat(result).contains("酷奇烧腊饭")
    }

    @Test
    fun strip_removesEveryPrivateNoteSnippet() {
        val raw = "候选商家A｜备注：私人评价甲；候选商家B｜备注：私人评价乙"

        val result = PrivateNoteGuard.strip(raw, listOf("私人评价甲", "私人评价乙"))

        assertThat(result).doesNotContain("私人评价甲")
        assertThat(result).doesNotContain("私人评价乙")
        assertThat(result).contains("候选商家A")
        assertThat(result).contains("候选商家B")
    }

    @Test
    fun strip_ignoresBlankNotesAndKeepsTextWhenEmpty() {
        val raw = "招牌菜A ¥8.50 11:30自取"

        assertThat(PrivateNoteGuard.strip(raw, listOf("  ", ""))).isEqualTo(raw)
        assertThat(PrivateNoteGuard.strip(raw, emptyList())).isEqualTo(raw)
    }

    @Test
    fun strip_summaryNeverCarriesPrivateNoteEvenWhenRedactionDisabled() {
        val raw = "备注：老板人很随和，上次少给了酱；明日11:30自取"
        val notes = listOf("老板人很随和，上次少给了酱")

        val summary = PrivateNoteGuard.strip(raw, notes)

        assertThat(summary).doesNotContain("老板人很随和")
        assertThat(summary).doesNotContain("少给了酱")
        assertThat(summary).contains("明日11:30自取")
    }
}
