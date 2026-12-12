package com.campuseats.ui.merchant

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.campuseats.core.AppContainer
import com.campuseats.notify.ActiveNotificationSourceItem
import com.campuseats.notify.ActiveNotificationSourceMerger
import com.campuseats.parser.StoredKeywordList
import com.campuseats.storage.CaptureAuditLog
import com.campuseats.storage.GroupListSourceDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferences
import com.campuseats.storage.WatchSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * 冷启动导群向导宿主：持有候选合并、勾选归属与批量建源确认状态。
 *
 * 候选来自通知栏活跃会话 + 近 7 天本地未绑定群通知元数据（双来源在编排层去重合并）；
 * 正文不进入本页；确认后整批在一个事务内落库。装配侧只注入商家清单、快建商家、截图导入入口与提示回调。
 */
class NotificationSourceWizardHostState(
    private val container: AppContainer,
    private val scope: CoroutineScope,
    val onQuickCreateMerchant: suspend (String, SupplyMode) -> String?,
    val onOpenScreenshotImport: () -> Unit,
    private val onShowMessage: (String) -> Unit,
) {
    /** 最新商家清单快照，由装配侧在每次重组时回填。 */
    var activeMerchants: List<MerchantProfile> = emptyList()

    /** 最新全局关键词快照，由装配侧在每次重组时回填。 */
    var globalKeywords: StoredKeywordList = StoredKeywordList()

    var open by mutableStateOf(false)
        private set
    var candidates by mutableStateOf<List<ActiveNotificationSourceItem>>(emptyList())
        private set

    val zoneId: ZoneId get() = container.clock.zoneId()

    fun open() { open = true }
    fun dismiss() { open = false }

    suspend fun refresh(
        auditLogs: List<CaptureAuditLog>,
        watchSources: List<WatchSource>,
        ignoredSources: Set<String>,
    ) {
        val systemSessions = runCatching { container.activeNotificationSource.activeSessions() }
            .getOrDefault(emptyList())
        candidates = ActiveNotificationSourceMerger.merge(
            systemSessions = systemSessions,
            localLogs = auditLogs,
            boundNames = watchSources.map { it.sourceName }.toSet(),
            ignoredSources = ignoredSources,
            clock = container.clock,
        )
    }

    fun confirm(drafts: List<GroupListSourceDraft>) {
        scope.launch {
            runCatching {
                container.watchSourceRepository.bindGroupListSources(
                    drafts,
                    globalKeywords,
                )
            }.onSuccess { saved ->
                dismiss()
                onShowMessage("已绑定 ${saved.size} 个发团来源")
            }.onFailure { onShowMessage(it.message ?: "批量建源失败") }
        }
    }
}

/**
 * 装配侧向导工厂：打开时按最新审计日志 / 已绑定来源 / 屏蔽来源合并候选。
 */
@Composable
fun rememberNotificationSourceWizardHost(
    container: AppContainer,
    scope: CoroutineScope,
    activeMerchants: List<MerchantProfile>,
    auditLogs: List<CaptureAuditLog>,
    watchSources: List<WatchSource>,
    preferences: UserPreferences,
    onQuickCreateMerchant: suspend (String, SupplyMode) -> String?,
    onOpenScreenshotImport: () -> Unit,
    onShowMessage: (String) -> Unit,
): NotificationSourceWizardHostState {
    val state = remember(container, scope) {
        NotificationSourceWizardHostState(
            container = container,
            scope = scope,
            onQuickCreateMerchant = onQuickCreateMerchant,
            onOpenScreenshotImport = onOpenScreenshotImport,
            onShowMessage = onShowMessage,
        )
    }
    state.activeMerchants = activeMerchants
    state.globalKeywords = preferences.globalKeywords
    LaunchedEffect(state.open, auditLogs, watchSources, preferences.ignoredSources) {
        if (state.open) {
            state.refresh(auditLogs, watchSources, preferences.ignoredSources.toSet())
        }
    }
    return state
}

/** 渲染向导对话框；未打开时不挂载任何内容。 */
@Composable
fun NotificationSourceWizardHost(state: NotificationSourceWizardHostState) {
    if (!state.open) return
    NotificationSourceWizardDialog(
        candidates = state.candidates,
        merchants = state.activeMerchants,
        zoneId = state.zoneId,
        onQuickCreateMerchant = state.onQuickCreateMerchant,
        onConfirm = state::confirm,
        onDismiss = state::dismiss,
        onOpenScreenshotImport = {
            state.dismiss()
            state.onOpenScreenshotImport()
        },
    )
}
