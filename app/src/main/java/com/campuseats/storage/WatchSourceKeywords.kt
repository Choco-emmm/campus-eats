package com.campuseats.storage

/** 把「甲,乙 丙、丁」这类输入切成去重词表。 */
fun parseWatchKeywords(raw: String): List<String> =
    raw.split(',', '，', '、', ' ', '\n', ';', '；')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
