package com.campuseats.notify

import com.campuseats.core.DAY_MILLIS
import com.campuseats.storage.CaptureAuditLog
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 双来源合并：通知栏活跃会话 + 近 7 天本地未绑定群通知元数据按群名去重；
 * 隐私脱敏：候选模型只含群名 / 来源 App / 最近活跃时间，不带任何正文字段。
 */
class ActiveNotificationSourceMergerTest {

    private val clock = FakeClock(1_760_000_000_000L)

    private fun localLog(
        title: String,
        createdAtEpochMillis: Long,
        sourceName: String = "WECHAT_GROUP",
        outcome: String = "LeadCreated",
    ) = CaptureAuditLog(
        id = "log-$title",
        sourceName = sourceName,
        channelId = "message_channel_x",
        title = title,
        bodyPreview = "明天 11:40 开团",
        outcome = outcome,
        cleaned = false,
        leadId = null,
        activityId = null,
        rejectReason = null,
        createdAtEpochMillis = createdAtEpochMillis,
    )

    @Test
    fun mergesSystemAndLocal_sameGroupNameDeduped_keepsLatestActivity() {
        val system = listOf(
            ActiveNotificationSourceItem("一号食堂团购群", "微信", 1_760_000_000_000L - 1_000),
        )
        val local = listOf(
            localLog("一号食堂团购群", 1_760_000_000_000L),
        )

        val merged = ActiveNotificationSourceMerger.merge(
            systemSessions = system,
            localLogs = local,
            boundNames = emptySet(),
            ignoredSources = emptySet(),
            clock = clock,
        )

        assertThat(merged).hasSize(1)
        assertThat(merged.first().groupName).isEqualTo("一号食堂团购群")
        // 同名取最近活跃的一条：本地记录时间更新，保留本地来源口径。
        assertThat(merged.first().lastActiveEpochMillis).isEqualTo(1_760_000_000_000L)
        assertThat(merged.first().sourceApp).isEqualTo("微信群")
    }

    @Test
    fun keepsSystemOnlyAndLocalOnlyCandidates() {
        val system = listOf(
            ActiveNotificationSourceItem("在线活跃会话", "微信", 1_760_000_000_000L),
        )
        val local = listOf(
            localLog("历史沉淀群", 1_760_000_000_000L - DAY_MILLIS),
        )

        val merged = ActiveNotificationSourceMerger.merge(
            systemSessions = system,
            localLogs = local,
            boundNames = emptySet(),
            ignoredSources = emptySet(),
            clock = clock,
        )

        assertThat(merged.map { it.groupName }).containsExactly("在线活跃会话", "历史沉淀群")
    }

    @Test
    fun dropsBoundAndIgnoredNames() {
        val system = listOf(
            ActiveNotificationSourceItem("已绑定群", "微信", 1L),
            ActiveNotificationSourceItem("被屏蔽群", "微信", 2L),
        )
        val local = listOf(
            localLog("已绑定群", 3L),
            localLog("被屏蔽群", 4L),
        )

        val merged = ActiveNotificationSourceMerger.merge(
            systemSessions = system,
            localLogs = local,
            boundNames = setOf("已绑定群"),
            ignoredSources = setOf("被屏蔽群"),
            clock = clock,
        )

        assertThat(merged).isEmpty()
    }

    @Test
    fun localLogsOlderThanSevenDaysAreDropped() {
        val local = listOf(
            localLog("八天前的群", clock.nowEpochMillis() - 8 * DAY_MILLIS),
            localLog("三天前的群", clock.nowEpochMillis() - 3 * DAY_MILLIS),
        )

        val merged = ActiveNotificationSourceMerger.merge(
            systemSessions = emptyList(),
            localLogs = local,
            boundNames = emptySet(),
            ignoredSources = emptySet(),
            clock = clock,
        )

        assertThat(merged.map { it.groupName }).containsExactly("三天前的群")
    }

    @Test
    fun privacy_modelCarriesNoBodyOrTitleFields() {
        val item = ActiveNotificationSourceItem("群名", "微信", 1L)
        val forbiddenFieldNames = setOf(
            "body", "text", "rawBody", "title", "content", "message", "bodyPreview", "displayText",
        )
        val declaredFields = ActiveNotificationSourceItem::class.java.declaredFields.map { it.name }
        assertThat(declaredFields).containsNoneIn(forbiddenFieldNames)

        assertThat(item.groupName).isEqualTo("群名")
        assertThat(item.sourceApp).isEqualTo("微信")
        assertThat(item.lastActiveEpochMillis).isEqualTo(1L)
    }
}
