package com.campuseats.release

/** 更新日志中的一个版本段：`## [版本名] - YYYY-MM-DD` 加其后的正文。 */
data class ChangelogEntry(
    val versionName: String,
    val publishedAt: String,
    val notes: String,
)

/**
 * 解析根目录 `CHANGELOG.md`。文件顺序即时间倒序：最新版本在最上方，
 * 所以这里不做任何排序，只校验结构完整性。
 */
object Changelog {
    private val versionHeader = Regex("""^##\s*\[([^\]]+)\]\s*-\s*(\d{4}-\d{2}-\d{2})\s*$""")

    fun parse(markdown: String): List<ChangelogEntry> {
        val entries = mutableListOf<ChangelogEntry>()
        var currentName: String? = null
        var currentDate: String? = null
        val body = mutableListOf<String>()

        fun flush() {
            val name = currentName ?: return
            val date = currentDate ?: return
            val notes = body.dropWhile { it.isBlank() }
                .dropLastWhile { it.isBlank() }
                .joinToString("\n")
                .trim()
            require(notes.isNotEmpty()) { "更新日志中版本 $name 缺少更新说明" }
            entries += ChangelogEntry(versionName = name, publishedAt = date, notes = notes)
        }

        markdown.lines().forEach { line ->
            val trimmed = line.trim()
            val header = versionHeader.find(trimmed)
            when {
                header != null -> {
                    flush()
                    currentName = header.groupValues[1].trim()
                    currentDate = header.groupValues[2]
                    body.clear()
                }
                trimmed.startsWith("## ") -> {
                    flush()
                    currentName = null
                    currentDate = null
                    body.clear()
                }
                currentName != null -> body += line
            }
        }
        flush()

        require(entries.isNotEmpty()) { "更新日志中没有任何版本段，请按 `## [版本名] - YYYY-MM-DD` 补充" }
        val duplicates = entries.groupBy { it.versionName }.filterValues { it.size > 1 }.keys
        require(duplicates.isEmpty()) { "更新日志中版本 ${duplicates.joinToString()} 重复出现" }
        return entries
    }
}
