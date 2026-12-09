package com.campuseats.ui.purchase

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.campuseats.core.AppContainer
import com.campuseats.purchase.PurchaseAdviceResult
import com.campuseats.purchase.PurchaseAdviceService
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PantrySpaceSnapshot
import com.campuseats.storage.PantrySpaceStatus
import com.campuseats.storage.PantryStorageType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 采购建议视图协调器：持有当前结果、当下需求输入与加载态；
 * 开团处置变更回写本地仓库，渠道跳转与商家详情回调给装配层。
 */
class PurchaseAdviceCoordinator(
    private val service: PurchaseAdviceService,
    private val groupBuyRepository: GroupBuyRepository,
    private val scope: CoroutineScope,
) {
    var result by mutableStateOf<PurchaseAdviceResult?>(null)
        private set
    var loading by mutableStateOf(false)
        private set

    /** 本次一次性当下需求，只用于当次请求，不持久化、不写入画像预算。 */
    var oneShotDemand by mutableStateOf("")
        private set

    fun setDemand(value: String) {
        oneShotDemand = value
    }

    fun load(forceRefresh: Boolean = false) {
        scope.launch {
            val demand = oneShotDemand.ifBlank { null }
            val cached = if (forceRefresh) null else service.peek(demand)
            if (cached != null) {
                result = cached
                return@launch
            }
            loading = true
            result = service.advise(demand, forceRefresh)
            loading = false
        }
    }

    /** 手动重生成：忽略当日缓存，按当前一次性需求重新请求。 */
    fun regenerate() = load(forceRefresh = true)

    /** 空间配置变更后标脏建议缓存，避免下次生成命中旧结果。 */
    suspend fun markCacheDirty() = service.markCacheDirty()

    fun setDisposition(activityId: String, disposition: GroupBuyDisposition) {
        scope.launch {
            groupBuyRepository.setDisposition(activityId, disposition)
            service.markCacheDirty()
        }
    }
}

/** 视图宿主状态：协调器 + 空间在途快照 + 待处理线上团购 + 建议偏好改动回调。 */
class PurchaseAdviceHostState(
    val coordinator: PurchaseAdviceCoordinator,
    snapshot: PantrySpaceSnapshot,
    pendingOnlineActivities: List<GroupBuyActivity>,
    private val preferencesRepository: com.campuseats.storage.UserPreferencesRepository,
    private val adviceReminderScheduler: com.campuseats.purchase.AdviceReminderScheduler,
    private val hostScope: CoroutineScope,
    val onOpenByokSettings: () -> Unit,
    val onNavigateToMerchant: (String) -> Unit,
    val onLaunchPreferred: (MerchantProfile) -> Unit,
) {
    /** 空间与在途排单快照，随聚合流更新；重建宿主状态不会丢失对话态。 */
    var snapshot by mutableStateOf(snapshot)
        private set

    /** 待处理线上团购，随仓库流更新。 */
    var pendingOnlineActivities by mutableStateOf(pendingOnlineActivities)
        private set

    fun updateSnapshot(value: PantrySpaceSnapshot) { snapshot = value }

    fun updatePendingOnlineActivities(value: List<GroupBuyActivity>) {
        pendingOnlineActivities = value
    }

    /** 采购建议弹层对话态：开启即触发一次加载，关闭即释放。 */
    var dialogOpen by mutableStateOf(false)
        private set

    fun open() {
        dialogOpen = true
        coordinator.load()
    }

    fun dismiss() {
        dialogOpen = false
    }

    /** 自动生成开关：写偏好后按新开关重排每日闹钟。 */
    fun toggleAutoGenerate(enabled: Boolean) {
        hostScope.launch {
            preferencesRepository.setAdviceAutoGenerateEnabled(enabled)
            adviceReminderScheduler.onEnabledToggled(enabled)
        }
    }

    /** 自动生成时刻变更：写偏好后重排每日闹钟。 */
    fun setDailyTime(hour: Int, minute: Int) {
        hostScope.launch {
            preferencesRepository.setAdviceDailyTime(hour, minute)
            adviceReminderScheduler.onTimeChanged()
        }
    }

    /** 回写某温区手动饱和度；写库后标脏建议缓存，下次生成读取最新空间配置。 */
    fun setSpaceStatus(storage: PantryStorageType, status: PantrySpaceStatus) {
        hostScope.launch {
            preferencesRepository.setPantrySpaceStatus(storage, status)
            coordinator.markCacheDirty()
        }
    }

    /** 回写某温区建议件数上限；传 null 清除。写库后标脏建议缓存。 */
    fun setSpaceCap(storage: PantryStorageType, cap: Int?) {
        hostScope.launch {
            preferencesRepository.setPantrySoftItemCap(storage, cap)
            coordinator.markCacheDirty()
        }
    }

    /** 回写某温区一句话容积备注；空白清除。写库后标脏建议缓存。 */
    fun setSpaceNote(storage: PantryStorageType, note: String?) {
        hostScope.launch {
            preferencesRepository.setPantryCapacityNote(storage, note)
            coordinator.markCacheDirty()
        }
    }
}

@Composable
fun rememberPurchaseAdviceHost(
    container: AppContainer,
    onOpenByokSettings: () -> Unit,
    onNavigateToMerchant: (String) -> Unit,
    onLaunchPreferred: (MerchantProfile) -> Unit,
): PurchaseAdviceHostState {
    val scope = rememberCoroutineScope()
    val coordinator = remember(container) {
        PurchaseAdviceCoordinator(
            service = container.purchaseAdviceService,
            groupBuyRepository = container.groupBuyRepository,
            scope = scope,
        )
    }
    val host = remember(container) {
        PurchaseAdviceHostState(
            coordinator = coordinator,
            snapshot = PantrySpaceSnapshot(zones = emptyList(), inflightOrders = emptyList()),
            pendingOnlineActivities = emptyList(),
            preferencesRepository = container.preferencesRepository,
            adviceReminderScheduler = container.adviceReminderScheduler,
            hostScope = scope,
            onOpenByokSettings = onOpenByokSettings,
            onNavigateToMerchant = onNavigateToMerchant,
            onLaunchPreferred = onLaunchPreferred,
        )
    }
    val snapshot by container.pantrySpaceInflightService.observeSnapshot()
        .collectAsState(initial = PantrySpaceSnapshot(zones = emptyList(), inflightOrders = emptyList()))
    val pendingOnlineActivities by container.groupBuyRepository.observePendingOnlineActivities()
        .collectAsState(initial = emptyList())
    LaunchedEffect(snapshot) { host.updateSnapshot(snapshot) }
    LaunchedEffect(pendingOnlineActivities) { host.updatePendingOnlineActivities(pendingOnlineActivities) }
    return host
}
