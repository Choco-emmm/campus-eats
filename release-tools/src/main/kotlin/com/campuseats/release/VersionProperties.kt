package com.campuseats.release

/**
 * 发版版本三元组：整数版本号用于比较新旧，语义化版本名用于展示与 APK 命名，
 * minSdk 同时约束清单里的兼容判定与 Android 构建。
 */
data class VersionInfo(
    val versionCode: Int,
    val versionName: String,
    val minSdk: Int,
)

/**
 * 解析 `app/version.properties`。手工逐行解析而不走 [java.util.Properties]，
 * 因为后者按 ISO-8859-1 读取，中文注释会乱码。
 */
object VersionProperties {
    fun parse(text: String): VersionInfo {
        val values = mutableMapOf<String, String>()
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val separator = line.indexOf('=')
            require(separator > 0) { "版本配置行应为 KEY=VALUE 格式：$raw" }
            values[line.substring(0, separator).trim()] = line.substring(separator + 1).trim()
        }

        val versionCode = values["VERSION_CODE"]?.toIntOrNull()
            ?: throw IllegalArgumentException("版本配置缺少合法的 VERSION_CODE")
        val versionName = values["VERSION_NAME"]?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("版本配置缺少 VERSION_NAME")
        val minSdk = values["MIN_SDK"]?.toIntOrNull()
            ?: throw IllegalArgumentException("版本配置缺少合法的 MIN_SDK")

        return VersionInfo(versionCode = versionCode, versionName = versionName, minSdk = minSdk)
    }
}
