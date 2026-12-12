package com.campuseats.ui.settings

import com.campuseats.parser.LocalKeywordCategory
import com.campuseats.parser.StoredKeywordList

/**
 * 三类词表的生效词数摘要，例如「开团 11 词 · 停接 10 词 · 屏蔽 25 词」。
 *
 * 设置页入口卡与「识别词表」二级页共用同一份口径，避免两处文案漂移。
 */
fun keywordLexiconSummary(global: StoredKeywordList): String =
    LocalKeywordCategory.entries.joinToString(" · ") { category ->
        "${category.displayName.removeSuffix("词")} ${global.words(category).size} 词"
    }
