package com.campuseats.release

import java.io.File

/**
 * CLI 入口，由 Gradle `:release-tools:generateDistribution` 任务或 CI 直接调用。
 * 任一输入缺失或版本不一致都会以非零退出码失败，绝不在 CI 里静默产出半套产物。
 */
fun main(args: Array<String>) {
    val options = parseArguments(args)
    val versionPropertiesFile = options.requireExisting("version-properties")
    val changelogFile = options.requireExisting("changelog")
    val sitePageFile = options.requireExisting("site-page")
    val apkFile = options.requireExisting("apk")
    val outputDir = File(options.require("out"))

    val version = VersionProperties.parse(versionPropertiesFile.readText())
    val entries = Changelog.parse(changelogFile.readText())

    val distribution = DistributionBuilder(outputDir, sitePageFile.toPath())
        .write(version, entries, apkFile)

    println("版本 ${version.versionName}（versionCode ${version.versionCode}）")
    println("清单：${distribution.manifest.path}")
    println("静态页：${distribution.sitePage.path}")
    println("APK：${distribution.apk.path}")
}

private fun parseArguments(args: Array<String>): Map<String, String> {
    val options = mutableMapOf<String, String>()
    var index = 0
    while (index < args.size) {
        val key = args[index].removePrefix("--")
        val value = args.getOrNull(index + 1) ?: error("参数 --$key 缺少取值")
        options[key] = value
        index += 2
    }
    return options
}

private fun Map<String, String>.require(key: String): String =
    this[key]?.takeIf { it.isNotBlank() } ?: error("缺少必需参数 --$key")

private fun Map<String, String>.requireExisting(key: String): File {
    val file = File(require(key))
    require(file.exists()) { "参数 --$key 指向的文件不存在：${file.path}" }
    return file
}
