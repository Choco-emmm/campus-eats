package com.campuseats.storage

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class NotificationSamplesTest {
    @Test
    fun repeatedMessagesCollapseAtFirstLocalTimestampWithoutMergingDifferentMenus() {
        fun message(time: String, body: String) = DurableInboxEntry(
            time, "早餐群", "A", body, Instant.parse(time).toEpochMilli(), InboxStatus.DONE,
            0, null, Long.MAX_VALUE, null, false,
        )
        val samples = listOf(
            message("2026-12-15T03:00:00Z", "午饭 12 点"),
            message("2026-12-14T16:01:00Z", "欢迎  入群"),
            message("2026-12-15T02:40:00Z", "欢迎\n入群"),
            message("2026-12-14T15:00:00Z", " 欢迎 入群 "),
            message("2026-12-14T16:00:00Z", "午饭 11 点"),
        )
        assertThat(formatNotificationSamples(samples, ZoneId.of("Asia/Shanghai"))).isEqualTo(
            "12-14 (周一) 23:00 欢迎 入群 ×3\n12-15 (周二) 00:00 午饭 11 点\n12-15 (周二) 11:00 午饭 12 点",
        )
    }
}
