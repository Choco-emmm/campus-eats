package com.campuseats.parser

/**
 * 折叠通知正文的按行去重：同一来源重复带回的历史行只保留首次出现，
 * 指纹按「忽略大小写 + 行内空白归一」判定；纯 Kotlin，零 Android 依赖，可 JVM 直跑。
 */
internal object MessageLineDedupe {

    /** 拆分正文为非空白行；保留原始行文本，仅去掉首尾空白。 */
    fun linesOf(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        return text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
    }

    /** 行指纹：忽略大小写与行内空白差异，供跨通知重复判定。 */
    fun fingerprint(line: String): String =
        line.lowercase().replace(Regex("\\s+"), " ")

    /**
     * 合并既有正文与新正文：保留既有行顺序，新正文里指纹未出现过的行才追加；
     * 新正文内部重复行只留第一条。两者都为空时返回 null。
     */
    fun mergeDistinct(existing: String?, incoming: String?): String? {
        val existingLines = linesOf(existing)
        val seen = existingLines.mapTo(mutableSetOf()) { fingerprint(it) }
        val merged = existingLines.toMutableList()
        linesOf(incoming).forEach { line ->
            if (seen.add(fingerprint(line))) merged += line
        }
        return merged.ifEmpty { null }?.joinToString("\n")
    }
}
