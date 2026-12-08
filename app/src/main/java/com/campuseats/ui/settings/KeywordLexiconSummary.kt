package com.campuseats.ui.settings

import com.campuseats.parser.GroupBuyKeywords
import com.campuseats.parser.LocalCaptureRules
import com.campuseats.parser.LocalKeywordCategory

/**
 * 三类词表的生效词数摘要，例如「开团 11 词 · 停接 10 词 · 屏蔽 25 词」。
 *
 * 设置页入口卡与「识别词表」二级页共用同一份口径，避免两处文案漂移。
 */
fun keywordLexiconSummary(rules: LocalCaptureRules): String =
    LocalKeywordCategory.entries.joinToString(" · ") { category ->
        val count = GroupBuyKeywords.effectiveKeywords(category, rules).size
        "${category.displayName.removeSuffix("词")} $count 词"
    }
