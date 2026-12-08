package com.campuseats.release

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class ChangelogTest {

    private val markdown = """
        # 更新日志

        本文件是面向用户的更新日志唯一数据源。

        ## [0.3.0] - 2026-12-20

        - 新增应用内更新与校验下载。
        - 修复深色模式下徽标对比度。

        ## [0.2.0] - 2026-12-08

        - 首页轻提示横幅。
    """.trimIndent()

    @Test
    fun `parses version headers newest first with dates and notes`() {
        val entries = Changelog.parse(markdown)

        assertThat(entries.map { it.versionName }).containsExactly("0.3.0", "0.2.0").inOrder()
        assertThat(entries[0].publishedAt).isEqualTo("2026-12-20")
        assertThat(entries[0].notes).isEqualTo(
            """
            - 新增应用内更新与校验下载。
            - 修复深色模式下徽标对比度。
            """.trimIndent(),
        )
        assertThat(entries[1].notes).isEqualTo("- 首页轻提示横幅。")
    }

    @Test
    fun `keeps file order rather than sorting so the newest entry stays on top`() {
        val outOfOrder = """
            ## [0.2.0] - 2026-12-08

            - 旧版本。

            ## [0.3.0] - 2026-12-20

            - 新版本。
        """.trimIndent()

        val entries = Changelog.parse(outOfOrder)

        assertThat(entries.map { it.versionName }).containsExactly("0.2.0", "0.3.0").inOrder()
    }

    @Test
    fun `rejects a changelog without any version section`() {
        val failure = assertThrows(IllegalArgumentException::class.java) {
            Changelog.parse("# 更新日志\n\n还没有任何版本。")
        }

        assertThat(failure).hasMessageThat().contains("版本")
    }

    @Test
    fun `rejects a version section without notes`() {
        val failure = assertThrows(IllegalArgumentException::class.java) {
            Changelog.parse("## [0.3.0] - 2026-12-20\n\n## [0.2.0] - 2026-12-08\n\n- 首页轻提示横幅。")
        }

        assertThat(failure).hasMessageThat().contains("0.3.0")
    }

    @Test
    fun `rejects duplicate version names`() {
        val failure = assertThrows(IllegalArgumentException::class.java) {
            Changelog.parse(
                """
                ## [0.3.0] - 2026-12-20

                - 一。

                ## [0.3.0] - 2026-12-08

                - 二。
                """.trimIndent(),
            )
        }

        assertThat(failure).hasMessageThat().contains("0.3.0")
    }
}
