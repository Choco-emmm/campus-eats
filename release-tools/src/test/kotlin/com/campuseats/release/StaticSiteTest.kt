package com.campuseats.release

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

class StaticSiteTest {

    private val repoRoot = File(System.getProperty("user.dir")).parentFile
    private val page = repoRoot.resolve("release/site/index.html").readText()

    @Test
    fun `reads the manifest through a relative path so the page survives host changes`() {
        assertThat(page).contains("fetch(\"./latest.json\"")
    }

    @Test
    fun `loads no external assets so it works without a CDN`() {
        assertThat(page).doesNotContain("http://")
        assertThat(page).doesNotContain("https://")
        assertThat(page).doesNotContain("src=\"//")
    }

    @Test
    fun `shows version size download button checksum and history`() {
        assertThat(page).contains("latest-version")
        assertThat(page).contains("apk-size")
        assertThat(page).contains("download-link")
        assertThat(page).contains("apk-sha256")
        assertThat(page).contains("history")
    }

    @Test
    fun `repository changelog top entry matches the version properties`() {
        val version = VersionProperties.parse(repoRoot.resolve("app/version.properties").readText())
        val entries = Changelog.parse(repoRoot.resolve("CHANGELOG.md").readText())

        assertThat(entries.first().versionName).isEqualTo(version.versionName)
    }
}
