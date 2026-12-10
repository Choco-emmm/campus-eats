package com.campuseats.ui.meal

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** 品名芯片的纯文本规则：新输入只认回车 / 中英文逗号 / 顿号，斜号属于品名本身；旧记录读回仍兼容历史分隔符。 */
class MealItemChipsTest {

    @Test
    fun entry_splitOnHalfWidthComma_fullWidthComma_andNewline() {
        assertThat(MealItemChips.parseEntry("招牌菜A,甜品B"))
            .containsExactly("招牌菜A", "甜品B").inOrder()
        assertThat(MealItemChips.parseEntry("招牌菜A，甜品B"))
            .containsExactly("招牌菜A", "甜品B").inOrder()
        assertThat(MealItemChips.parseEntry("招牌菜A\n甜品B"))
            .containsExactly("招牌菜A", "甜品B").inOrder()
        assertThat(MealItemChips.parseEntry("招牌菜A、甜品B"))
            .containsExactly("招牌菜A", "甜品B").inOrder()
    }

    @Test
    fun entry_keepsSlashAsPartOfNameAndTrimsBlanks() {
        assertThat(MealItemChips.parseEntry("番茄/炒蛋"))
            .containsExactly("番茄/炒蛋")
        assertThat(MealItemChips.parseEntry("  可乐  , ,  "))
            .containsExactly("可乐")
        assertThat(MealItemChips.parseEntry("")).isEmpty()
    }

    @Test
    fun legacy_flattensHistoricalSeparatorsIncludingSlashAndDeduplicates() {
        val legacy = listOf("招牌菜A、甜品B", "米饭/汤", "米饭、", "  ")
        assertThat(MealItemChips.parseLegacy(legacy))
            .containsExactly("招牌菜A", "甜品B", "米饭", "汤").inOrder()
    }

    @Test
    fun suggestions_excludeSelectedBlankAndDuplicate() {
        val suggestions = MealItemChips.suggestions(
            raw = listOf("可乐", "  ", "炸鸡", "可乐", "汉堡"),
            selected = listOf("可乐"),
        )
        assertThat(suggestions).containsExactly("炸鸡", "汉堡").inOrder()
    }
}
