package com.campuseats.ui.purchase

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.campuseats.core.AppContainer
import com.campuseats.purchase.PurchaseAdviceResult
import com.campuseats.purchase.PurchaseAdviceService
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PantrySpaceSnapshot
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
            loading = true
            result = service.advise(oneShotDemand.ifBlank { null }, forceRefresh)
            loading = false
        }
    }

    /** 手动重生成：忽略当日缓存，按当前一次性需求重新请求。 */
    fun regenerate() = load(forceRefresh = true)

    fun setDisposition(activityId: String, disposition: GroupBuyDisposition) {
        scope.launch {
            groupBuyRepository.setDisposition(activityId, disposition)
            service.markCacheDirty()
        }
    }
}

/** 视图宿主状态：协调器 + 顶部空间与在途概览快照。 */
class PurchaseAdviceHostState(
    val coordinator: PurchaseAdviceCoordinator,
    val snapshot: PantrySpaceSnapshot,
    val onOpenByokSettings: () -> Unit,
    val onNavigateToMerchant: (String) -> Unit,
    val onLaunchPreferred: (MerchantProfile) -> Unit,
)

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
    val snapshot by container.pantrySpaceInflightService.observeSnapshot()
        .collectAsState(initial = PantrySpaceSnapshot(zones = emptyList(), inflightOrders = emptyList()))
    return remember(container, snapshot) {
        PurchaseAdviceHostState(
            coordinator = coordinator,
            snapshot = snapshot,
            onOpenByokSettings = onOpenByokSettings,
            onNavigateToMerchant = onNavigateToMerchant,
            onLaunchPreferred = onLaunchPreferred,
        )
    }
}
