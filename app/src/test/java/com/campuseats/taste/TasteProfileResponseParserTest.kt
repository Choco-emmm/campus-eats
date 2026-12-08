package com.campuseats.taste

import com.campuseats.storage.MealSlot
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TasteProfileResponseParserTest {

    @Test
    fun stripsThinkBlockAndMarkdownFenceBeforeParsing() {
        val raw = """
            <think>用户偏好清淡，需要避开香菜。</think>
            ```json
            {
              "inferredLikes": [{"tag": "清汤", "evidenceCount": 3}],
              "softDislikes": ["油腻"],
              "slotHabits": {"LUNCH": "午餐偏快"},
              "summary": "偏好清淡家常"
            }
            ```
        """.trimIndent()

        val profile = TasteProfileResponseParser.parse(raw)

        assertThat(profile).isNotNull()
        assertThat(profile!!.inferredLikes.map { it.tag }).containsExactly("清汤")
        assertThat(profile.inferredLikes.first().evidenceCount).isEqualTo(3)
        assertThat(profile.softDislikes.map { it.tag }).containsExactly("油腻")
        assertThat(profile.slotHabits[MealSlot.LUNCH]).isEqualTo("午餐偏快")
        assertThat(profile.summary).isEqualTo("偏好清淡家常")
    }

    @Test
    fun acceptsBareJsonObjectWithoutFence() {
        val raw = """{"inferredLikes": [{"tag": "蒸菜", "evidenceCount": 2}], "summary": "清淡"}"""
        val profile = TasteProfileResponseParser.parse(raw)

        assertThat(profile?.inferredLikes?.map { it.tag }).containsExactly("蒸菜")
        assertThat(profile?.summary).isEqualTo("清淡")
    }

    @Test
    fun returnsNullWhenResponseIsNotUsable() {
        assertThat(TasteProfileResponseParser.parse(null)).isNull()
        assertThat(TasteProfileResponseParser.parse("")).isNull()
        assertThat(TasteProfileResponseParser.parse("抱歉，我无法分析")).isNull()
        assertThat(TasteProfileResponseParser.parse("{broken json")).isNull()
    }

    @Test
    fun unknownSlotKeysAreDropped() {
        val raw = """{"slotHabits": {"LUNCH": "午餐", "NIGHT": "未知时段"}}"""
        val profile = TasteProfileResponseParser.parse(raw)

        assertThat(profile?.slotHabits).containsExactly(MealSlot.LUNCH, "午餐")
    }
}
