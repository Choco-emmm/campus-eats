package com.campuseats.storage

/** 把「甲,乙 丙、丁」这类输入切成去重词表。 */
fun parseWatchKeywords(raw: String): List<String> =
    raw.split(',', '，', '、', ' ', '\n', ';', '；')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()

/** 列表归一化：逐项去空白、去掉空项、去重。 */
fun normalizeWatchKeywords(keywords: List<String>): List<String> =
    keywords.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
