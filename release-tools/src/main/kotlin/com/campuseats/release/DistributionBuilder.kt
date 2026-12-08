package com.campuseats.release

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** 一次分发产物的落盘位置，便于 CI 与日志引用。 */
data class Distribution(
    val manifest: File,
    val sitePage: File,
    val apk: File,
    val releaseNotes: File,
)

/**
 * 把清单、静态页、带版本号的 APK 与本次 Release 说明写到同一目录，
 * 目录内容可直接 rsync 到服务器静态根目录。
 */
class DistributionBuilder(
    private val outputDir: File,
    private val sitePagePath: Path,
) {
    fun write(version: VersionInfo, entries: List<ChangelogEntry>, apk: File): Distribution {
        val apkUrl = ReleaseManifest.defaultApkUrl(version.versionName)
        val manifest = File(outputDir, "latest.json")
        val sitePage = File(outputDir, "index.html")
        val versionedApk = File(outputDir, apkUrl)
        val releaseNotes = File(outputDir, "release-notes.md")

        versionedApk.parentFile.mkdirs()
        outputDir.mkdirs()

        manifest.writeText(ReleaseManifest.build(version, entries, apk, apkUrl), Charsets.UTF_8)
        Files.copy(sitePagePath, sitePage.toPath(), StandardCopyOption.REPLACE_EXISTING)
        Files.copy(apk.toPath(), versionedApk.toPath(), StandardCopyOption.REPLACE_EXISTING)
        releaseNotes.writeText(entries.first().notes + "\n", Charsets.UTF_8)

        return Distribution(
            manifest = manifest,
            sitePage = sitePage,
            apk = versionedApk,
            releaseNotes = releaseNotes,
        )
    }
}
