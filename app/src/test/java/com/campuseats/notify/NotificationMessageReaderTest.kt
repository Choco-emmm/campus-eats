package com.campuseats.notify

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 通知正文读取的类型兼容：消息原始值可能是数组、列表、单条消息对象或纯文本，
 * 类型不符的元素必须跳过而不是丢整条消息；解析过程不抛异常。
 */
class NotificationMessageReaderTest {

    @Test
    fun readMessageTexts_arrayOfText_returnsAllElements() {
        val raw = arrayOf("第一条消息", "第二条消息")

        assertThat(NotificationMessageReader.readMessageTexts(raw))
            .containsExactly("第一条消息", "第二条消息")
    }

    @Test
    fun readMessageTexts_arrayListOfText_returnsAllElements() {
        val raw = ArrayList(listOf("群消息 A", "群消息 B"))

        assertThat(NotificationMessageReader.readMessageTexts(raw))
            .containsExactly("群消息 A", "群消息 B")
    }

    @Test
    fun readMessageTexts_plainText_singleValueIsKept() {
        assertThat(NotificationMessageReader.readMessageTexts("纯文本通知正文"))
            .containsExactly("纯文本通知正文")
    }

    @Test
    fun readMessageTexts_null_returnsEmpty() {
        assertThat(NotificationMessageReader.readMessageTexts(null)).isEmpty()
    }

    @Test
    fun readMessageTexts_mixedTypedElements_keepsTextAndSkipsUnknownTypes() {
        val raw = arrayOf("可读文本", 42, null, true)

        assertThat(NotificationMessageReader.readMessageTexts(raw)).containsExactly("可读文本")
    }

    @Test
    fun mergeExpandedText_joinNonBlankPartsInOrder() {
        val merged = NotificationMessageReader.mergeExpandedText(
            bigText = "折叠展开长文本",
            messages = listOf("消息一", "消息二"),
            textLines = listOf("补充行"),
        )

        assertThat(merged).isEqualTo(
            listOf("折叠展开长文本", "消息一", "消息二", "补充行").joinToString("\n")
        )
    }

    @Test
    fun mergeExpandedText_blankPartsAreDroppedAndNullWhenAllBlank() {
        assertThat(
            NotificationMessageReader.mergeExpandedText(
                bigText = "   ",
                messages = emptyList(),
                textLines = emptyList(),
            )
        ).isNull()

        val merged = NotificationMessageReader.mergeExpandedText(
            bigText = null,
            messages = listOf("  "),
            textLines = listOf("补充行"),
        )
        assertThat(merged).isEqualTo("补充行")
    }
}
