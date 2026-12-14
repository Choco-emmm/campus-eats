package com.campuseats.ui.merchant

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.campuseats.parser.ParseMode
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.TriggerAttachmentKind
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.WatchSourceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 发团来源绑定编排：新增来源，以及商家保存时把勾选「同时绑定为发团来源」的
 * 纯群名微信群入口一并绑定；失败分支显式汇总到提示条，不在编排层静默吞掉。
 */
class WatchSourceBindingCoordinator internal constructor(
    private val repository: WatchSourceRepository,
    private val scope: CoroutineScope,
    private val onMessage: (String) -> Unit,
) {
    fun addSource(
        merchantId: String,
        name: String,
        type: WatchSourceType,
        keywordList: StoredKeywordList,
        pickupPointIds: List<String> = emptyList(),
        triggerMode: TriggerMode = TriggerMode.CONDITIONAL,
        parseMode: ParseMode = ParseMode.LOCAL_ONLY,
        triggerAtAll: Boolean = false,
        triggerSenders: List<String> = emptyList(),
        triggerAttachments: List<TriggerAttachmentKind> = emptyList(),
        triggerKeywords: List<String> = emptyList(),
    ) {
        scope.launch {
            runCatching {
                repository.save(
                    merchantId = merchantId,
                    sourceName = name,
                    sourceType = type,
                    keywordList = keywordList,
                    pickupPointIds = pickupPointIds,
                    triggerMode = triggerMode,
                    parseMode = parseMode,
                    triggerAtAll = triggerAtAll,
                    triggerSenders = triggerSenders,
                    triggerAttachments = triggerAttachments,
                    triggerKeywords = triggerKeywords,
                )
            }.onSuccess { onMessage("已绑定发团来源：$name") }
                .onFailure { onMessage(it.message ?: "绑定发团来源失败") }
        }
    }

    fun bindFlagged(merchantId: String, draft: MerchantDraft) {
        draft.channels
            .filter { it.bindAsWatchSource }
            .forEach { channel ->
                val target = channel.rawTarget.trim()
                if (target.isEmpty()) return@forEach
                scope.launch {
                    runCatching {
                        repository.save(
                            merchantId = merchantId,
                            sourceName = target,
                            sourceType = WatchSourceType.GROUP_CHAT,
                        )
                    }.onFailure { onMessage(it.message ?: "绑定发团来源失败") }
                }
            }
    }
    fun updateSupportedPoints(sourceId: String, pointIds: List<String>) {
        scope.launch {
            runCatching {
                repository.replaceSupportedPointIds(sourceId, pointIds)
            }.onSuccess {
                onMessage(
                    if (pointIds.isEmpty()) "已恢复继承商家默认取餐点" else "已更新来源取餐点",
                )
            }.onFailure { onMessage(it.message ?: "更新来源取餐点失败") }
        }
    }

    fun restoreMerchantDefaultPoints(sourceId: String) {
        scope.launch {
            runCatching {
                repository.replaceSupportedPointIds(sourceId, emptyList())
            }.onSuccess { onMessage("已恢复继承商家默认取餐点") }
                .onFailure { onMessage(it.message ?: "恢复继承商家默认失败") }
        }
    }
}

@Composable
fun rememberWatchSourceBindingCoordinator(
    repository: WatchSourceRepository,
    scope: CoroutineScope,
    onMessage: (String) -> Unit,
): WatchSourceBindingCoordinator {
    val latestMessage = rememberUpdatedState(onMessage)
    return remember(repository, scope) {
        WatchSourceBindingCoordinator(repository, scope) { latestMessage.value(it) }
    }
}
