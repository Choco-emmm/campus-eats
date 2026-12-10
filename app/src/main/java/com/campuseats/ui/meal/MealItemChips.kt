package com.campuseats.ui.meal

/**
 * 品名芯片的文本规则。
 *
 * 新输入只在回车、中英文逗号、顿号处落地为芯片；斜号是品名本身的一部分，不再切分。
 * 旧记录读回时仍兼容历史自由文本用过的斜号等分隔符，把每段展开成独立芯片。
 */
internal object MealItemChips {

    /** 录入中的草稿文本：切分出可落地的品名芯片，空白段丢弃。 */
    fun parseEntry(raw: String): List<String> =
        raw.split('\n', ',', '，', '、')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    /** 旧记录读回：历史分隔符（含斜号、换行）全部展开，按出现顺序去重。 */
    fun parseLegacy(raw: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        raw.forEach { entry ->
            entry.split('、', ',', '，', '/', '\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { out.add(it) }
        }
        return out.toList()
    }

    /** 快捷点选建议：去掉已选芯片、空白与重复项，保持原始顺序。 */
    fun suggestions(raw: List<String>, selected: List<String>): List<String> {
        val chosen = selected.toSet()
        val out = LinkedHashSet<String>()
        raw.map { it.trim() }
            .filter { it.isNotEmpty() && it !in chosen }
            .forEach { out.add(it) }
        return out.toList()
    }
}
