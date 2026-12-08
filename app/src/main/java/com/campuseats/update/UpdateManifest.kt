package com.campuseats.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.net.URI

/** 清单里的最新版本，`apkUrl` 已解析为可直接请求的绝对地址。 */
data class UpdateRelease(
    val versionCode: Int,
    val versionName: String,
    val publishedAt: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val sha256: String,
    val minSdk: Int,
    val notes: String,
)

data class UpdateHistoryEntry(
    val versionName: String,
    val publishedAt: String,
    val notes: String,
)

data class UpdateManifest(
    val latest: UpdateRelease,
    val history: List<UpdateHistoryEntry>,
)

/**
 * 解析静态分发清单 `latest.json`。
 * 只读取已知字段，未知扩展字段一律忽略，保证老版本 App 面对新清单仍能工作。
 */
object UpdateManifestParser {
    fun parse(text: String, baseUrl: String?): UpdateManifest {
        val root = Json.parseToJsonElement(text).jsonObject
        val latestJson = root["latest"]?.jsonObject
            ?: throw IllegalArgumentException("更新清单缺少 latest 字段")

        val latest = UpdateRelease(
            versionCode = latestJson.requiredInt("versionCode"),
            versionName = latestJson.requiredString("versionName"),
            publishedAt = latestJson.optionalString("publishedAt"),
            apkUrl = resolveApkUrl(baseUrl, latestJson.requiredString("apkUrl")),
            apkSizeBytes = latestJson.requiredLong("apkSizeBytes"),
            sha256 = latestJson.requiredString("sha256"),
            minSdk = latestJson.requiredInt("minSdk"),
            notes = latestJson.optionalString("notes"),
        )

        val history = (root["history"]?.jsonArray ?: emptyList()).map { element ->
            val entry = element.jsonObject
            UpdateHistoryEntry(
                versionName = entry.requiredString("versionName"),
                publishedAt = entry.optionalString("publishedAt"),
                notes = entry.optionalString("notes"),
            )
        }

        return UpdateManifest(latest = latest, history = history)
    }

    private fun resolveApkUrl(baseUrl: String?, apkUrl: String): String {
        val trimmed = apkUrl.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        if (baseUrl.isNullOrBlank()) return trimmed
        return URI(baseUrl).resolve(trimmed).toString()
    }
}

private fun JsonObject.requiredString(key: String): String =
    this[key]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        ?: throw IllegalArgumentException("更新清单缺少 $key")

private fun JsonObject.optionalString(key: String): String =
    this[key]?.jsonPrimitive?.content.orEmpty()

private fun JsonObject.requiredInt(key: String): Int =
    this[key]?.jsonPrimitive?.int ?: throw IllegalArgumentException("更新清单缺少 $key")

private fun JsonObject.requiredLong(key: String): Long =
    this[key]?.jsonPrimitive?.long ?: throw IllegalArgumentException("更新清单缺少 $key")
