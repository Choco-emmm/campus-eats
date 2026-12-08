package com.campuseats.release

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.File

/**
 * 生成客户端与静态页共读的 `latest.json`。
 * 契约只允许向后兼容新增字段，客户端会忽略未知字段；既有字段语义不得改动。
 */
object ReleaseManifest {
    const val SCHEMA_VERSION = 1

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    fun defaultApkUrl(versionName: String): String = "apk/jinchi-v$versionName.apk"

    fun build(
        version: VersionInfo,
        entries: List<ChangelogEntry>,
        apk: File,
        apkUrl: String,
    ): String {
        require(entries.isNotEmpty()) { "更新日志为空，无法生成清单" }
        val latestEntry = entries.first()
        require(latestEntry.versionName == version.versionName) {
            "更新日志顶部版本 ${latestEntry.versionName} 与版本配置 ${version.versionName} 不一致"
        }

        val payload = buildJsonObject {
            put("schemaVersion", SCHEMA_VERSION)
            putJsonObject("latest") {
                put("versionCode", version.versionCode)
                put("versionName", version.versionName)
                put("publishedAt", latestEntry.publishedAt)
                put("apkUrl", apkUrl)
                put("apkSizeBytes", apk.length())
                put("sha256", ApkChecksum.sha256(apk))
                put("minSdk", version.minSdk)
                put("notes", latestEntry.notes)
            }
            put("history", buildJsonArray {
                entries.forEach { entry ->
                    add(buildJsonObject {
                        put("versionName", entry.versionName)
                        put("publishedAt", entry.publishedAt)
                        put("notes", entry.notes)
                    })
                }
            })
        }
        return json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), payload) + "\n"
    }
}
