package com.campuseats.release

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ReleaseManifestTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val version = VersionInfo(versionCode = 7, versionName = "0.3.0", minSdk = 29)
    private val entries = listOf(
        ChangelogEntry("0.3.0", "2026-12-20", "- 应用内更新。"),
        ChangelogEntry("0.2.0", "2026-12-08", "- 首页横幅。"),
    )

    @Test
    fun `hashes apk bytes with sha256 in lowercase hex`() {
        val apk = temporaryFolder.newFile("jinchi.apk").apply { writeText("abc") }

        assertThat(ApkChecksum.sha256(apk)).isEqualTo(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        )
    }

    @Test
    fun `writes schema version latest metadata and newest first history`() {
        val apk = temporaryFolder.newFile("jinchi.apk").apply { writeText("apk-bytes") }

        val json = ReleaseManifest.build(
            version = version,
            entries = entries,
            apk = apk,
            apkUrl = "apk/jinchi-v0.3.0.apk",
        )
        val root = Json.parseToJsonElement(json).jsonObject

        assertThat(root["schemaVersion"]!!.jsonPrimitive.int).isEqualTo(1)
        val latest = root["latest"]!!.jsonObject
        assertThat(latest["versionCode"]!!.jsonPrimitive.int).isEqualTo(7)
        assertThat(latest["versionName"]!!.jsonPrimitive.content).isEqualTo("0.3.0")
        assertThat(latest["publishedAt"]!!.jsonPrimitive.content).isEqualTo("2026-12-20")
        assertThat(latest["apkUrl"]!!.jsonPrimitive.content).isEqualTo("apk/jinchi-v0.3.0.apk")
        assertThat(latest["apkSizeBytes"]!!.jsonPrimitive.long).isEqualTo(apk.length())
        assertThat(latest["sha256"]!!.jsonPrimitive.content).isEqualTo(ApkChecksum.sha256(apk))
        assertThat(latest["minSdk"]!!.jsonPrimitive.int).isEqualTo(29)
        assertThat(latest["notes"]!!.jsonPrimitive.content).isEqualTo("- 应用内更新。")

        val history = root["history"]!!.jsonArray.map { it.jsonObject }
        assertThat(history.map { it["versionName"]!!.jsonPrimitive.content })
            .containsExactly("0.3.0", "0.2.0").inOrder()
        assertThat(history[1]["publishedAt"]!!.jsonPrimitive.content).isEqualTo("2026-12-08")
        assertThat(history[1]["notes"]!!.jsonPrimitive.content).isEqualTo("- 首页横幅。")
    }

    @Test
    fun `rejects a changelog whose top version differs from version properties`() {
        val apk = temporaryFolder.newFile("jinchi.apk").apply { writeText("apk-bytes") }

        val failure = assertThrows(IllegalArgumentException::class.java) {
            ReleaseManifest.build(
                version = version,
                entries = listOf(ChangelogEntry("0.2.0", "2026-12-08", "- 首页横幅。")),
                apk = apk,
                apkUrl = "apk/jinchi-v0.3.0.apk",
            )
        }

        assertThat(failure).hasMessageThat().contains("0.2.0")
        assertThat(failure).hasMessageThat().contains("0.3.0")
    }

    @Test
    fun `defaults apk url to a relative path for the versioned apk`() {
        assertThat(ReleaseManifest.defaultApkUrl("0.3.0")).isEqualTo("apk/jinchi-v0.3.0.apk")
    }

    @Test
    fun `is deterministic for the same inputs`() {
        val apk = temporaryFolder.newFile("jinchi.apk").apply { writeText("apk-bytes") }
        fun build() = ReleaseManifest.build(version, entries, apk, ReleaseManifest.defaultApkUrl("0.3.0"))

        assertThat(build()).isEqualTo(build())
        assertThat(Json.parseToJsonElement(build()) as JsonObject).isEqualTo(
            Json.parseToJsonElement(build()) as JsonObject,
        )
    }

    @Test
    fun `writes versioned apk site page and notes into the distribution directory`() {
        val apk = temporaryFolder.newFile("app-release.apk").apply { writeText("apk-bytes") }
        val sitePage = temporaryFolder.newFile("index.html").apply { writeText("<html>site</html>") }
        val output = File(temporaryFolder.root, "dist")

        val distribution = DistributionBuilder(output, sitePage.toPath()).write(version, entries, apk)

        assertThat(distribution.manifest.isFile).isTrue()
        assertThat(File(output, "index.html").readText()).isEqualTo("<html>site</html>")
        assertThat(File(output, "apk/jinchi-v0.3.0.apk").readBytes()).isEqualTo(apk.readBytes())
        assertThat(File(output, "release-notes.md").readText().trim()).isEqualTo("- 应用内更新。")
    }
}
