package com.campuseats.parser

/**
 * 通用上新空壳模板文案（ADR-0008 通知降噪）。
 *
 * 群接龙 / 快团团等小程序推送到通知栏时，具体商家与商品折叠在微信内部卡片里，
 * 系统通知只剩「商品上新通知」这类模板短句。配合「无匹配 / 候选商家、无日期 / 时间槽位」
 * 条件在编排层判定为噪音，不落库为捕获线索。
 */
object GenericShellTemplates {

    /** 命中即视为空壳模板的通用短语（去空白与标点后比较）。 */
    private val phrases: List<String> = listOf(
        "商品上新通知",
        "上新通知",
        "新品上架通知",
        "新商品上架通知",
    )

    /** 剥离空白与常见标点后，正文是否只剩下模板短语、没有任何残留信息。 */
    fun isGenericShellBody(text: String): Boolean {
        val cleaned = text.trim().filterNot {
            it.isWhitespace() || it in "，。！!？?、：:·…—-～~（）()【】[]「」『』"
        }
        if (cleaned.isEmpty()) return false
        var rest = cleaned
        for (phrase in phrases) {
            rest = rest.replace(phrase, "")
        }
        return rest.isEmpty()
    }
}
