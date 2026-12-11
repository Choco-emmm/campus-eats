package com.campuseats.storage.db

import com.campuseats.storage.BookingWindowRulesEnvelope
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.MealBookingWindow
import com.campuseats.storage.projection
import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Test

/**
 * #195 预订窗口信封读取级兼容：旧库列里存的单餐段午餐窗口 JSON，
 * 不能被「rules 默认空列表」的信封解码吞掉，必须还原成 LUNCH 规则且投影与旧值一致。
 */
class BookingWindowEnvelopeConverterTest {

    private val converters = RoomConverters()
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun legacyLunchWindowJson_readsBackAsLunchRule() {
        val legacy = MealBookingWindow(
            openMinuteOfDay = 11 * 60,
            cutoffMinuteOfDay = 12 * 60 + 30,
            openDayOffset = 1,
        )
        val raw = json.encodeToString(legacy)

        val envelope = converters.toRulesEnvelope(raw)

        assertThat(envelope).isNotNull()
        val rules = envelope!!.rules
        assertThat(rules).hasSize(1)
        val lunch = rules.single { it.slot == CampusMealSlot.LUNCH }
        assertThat(lunch.openMinuteOfDay).isEqualTo(11 * 60)
        assertThat(lunch.cutoffMinuteOfDay).isEqualTo(12 * 60 + 30)
        assertThat(lunch.openDayOffset).isEqualTo(1)
        // 旧午 / 晚窗口投影回填与旧值一致。
        val projection = rules.projection(CampusMealSlot.LUNCH)
        assertThat(projection.openMinuteOfDay).isEqualTo(legacy.openMinuteOfDay)
        assertThat(projection.cutoffMinuteOfDay).isEqualTo(legacy.cutoffMinuteOfDay)
        assertThat(projection.openDayOffset).isEqualTo(legacy.openDayOffset)
    }

    @Test
    fun newEnvelopeJson_roundTripsRules() {
        val envelope = BookingWindowRulesEnvelope(
            rules = listOf(
                com.campuseats.storage.BookingWindowRule(
                    id = "rule-dinner",
                    slot = CampusMealSlot.DINNER,
                    openMinuteOfDay = 17 * 60 + 30,
                    cutoffMinuteOfDay = 19 * 60,
                    openDayOffset = 1,
                ),
            ),
        )
        val raw = json.encodeToString(envelope)

        val decoded = converters.toRulesEnvelope(raw)

        assertThat(decoded).isNotNull()
        assertThat(decoded!!.rules).hasSize(1)
        val dinner = decoded.rules.single { it.slot == CampusMealSlot.DINNER }
        assertThat(dinner.openMinuteOfDay).isEqualTo(17 * 60 + 30)
        assertThat(dinner.openDayOffset).isEqualTo(1)
    }

    @Test
    fun blankOrNull_returnsNull() {
        assertThat(converters.toRulesEnvelope(null)).isNull()
        assertThat(converters.toRulesEnvelope("")).isNull()
        assertThat(converters.toRulesEnvelope("   ")).isNull()
    }

    @Test
    fun malformedJson_returnsEmptyEnvelopeWithoutCrash() {
        val decoded = converters.toRulesEnvelope("{not-a-json")

        assertThat(decoded).isNotNull()
        assertThat(decoded!!.rules).isEmpty()
    }
}
