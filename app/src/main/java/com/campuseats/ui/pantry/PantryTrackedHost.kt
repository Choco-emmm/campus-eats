package com.campuseats.ui.pantry

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.campuseats.core.AppContainer
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PantryItem
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantrySpaceSnapshot
import com.campuseats.storage.PantrySpaceStatus
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.ReplenishmentEntry
import com.campuseats.storage.TrackedItemDraft
import com.campuseats.storage.TrackedItemTag
import com.campuseats.ui.components.ChannelGuideCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 囤货 / 关注单品特性编排宿主：把现货、耗尽、临期、已入库订单与待补货清单的
 * 状态收集，以及入库、消耗、撤销、记一笔、关注单品保存 / 打标 / 删除、从囤货
 * 转常回购、拉起补货等回调，从根壳层下沉到 pantry 特征包。
 * 根壳层只负责装配依赖与槽位回调，不再内联特性级状态编排。
 */
class PantryTrackedHost internal constructor(
    private val container: AppContainer,
    private val merchants: () -> List<MerchantProfile>,
    private val guide: ChannelGuideCoordinator,
    private val copyGuideDirectJump: Boolean,
    private val scope: CoroutineScope,
    private val onMessage: (String) -> Unit,
    private val onPrefillMeal: (MealRecordDraft) -> Unit,
    private val onNavigateToMealRecord: (String) -> Unit,
    private val onNavigateToMerchantDetail: (String) -> Unit,
    private val stockState: State<List<PantryItem>>,
    private val depletedState: State<List<PantryItem>>,
    private val urgentState: State<List<PantryItem>>,
    private val importedOrderIdsState: State<Set<String>>,
    private val replenishmentState: State<List<ReplenishmentEntry>>,
    private val spaceSnapshotState: State<PantrySpaceSnapshot>,
) {
    val stock: List<PantryItem> get() = stockState.value
    val depleted: List<PantryItem> get() = depletedState.value
    val urgent: List<PantryItem> get() = urgentState.value
    val importedOrderIds: Set<String> get() = importedOrderIdsState.value
    val replenishment: List<ReplenishmentEntry> get() = replenishmentState.value
    val spaceSnapshot: PantrySpaceSnapshot get() = spaceSnapshotState.value

    fun savePantryDraft(draft: PantryItemDraft) {
        scope.launch {
            runCatching { container.pantryRepository.upsert(draft) }
                .onSuccess { onMessage("已入库「${it.itemName}」") }
                .onFailure { onMessage(it.message ?: "入库失败") }
        }
    }

    fun consumePantry(item: PantryItem) {
        scope.launch { container.pantryRepository.consumeOne(item.id) }
    }

    fun undoPantry(itemId: String) {
        scope.launch { container.pantryRepository.undoLastConsumption(itemId) }
    }

    fun logPantryMeal(item: PantryItem) {
        val merchantId = item.merchantId
        if (merchantId == null) {
            onMessage("私人来源条目暂不能记一笔")
            return
        }
        onPrefillMeal(
            MealRecordDraft(
                merchantId = merchantId,
                itemNames = listOf(item.itemName),
                paidPriceCents = item.referencePriceCents,
            ),
        )
        onNavigateToMealRecord(merchantId)
    }

    fun saveTrackedDraft(draft: TrackedItemDraft) {
        scope.launch {
            runCatching { container.trackedItemRepository.upsert(draft) }
                .onSuccess { onMessage("已记录关注单品「${it.itemName}」") }
                .onFailure { onMessage(it.message ?: "记录关注单品失败") }
        }
    }

    fun setTrackedTag(id: String, tag: TrackedItemTag) {
        scope.launch {
            runCatching { container.trackedItemRepository.setTag(id, tag) }
                .onFailure { onMessage(it.message ?: "更新单品标记失败") }
        }
    }

    fun deleteTracked(id: String) {
        scope.launch {
            runCatching { container.trackedItemRepository.delete(id) }
                .onFailure { onMessage(it.message ?: "删除关注单品失败") }
        }
    }

    fun staplePantryAsStaple(item: PantryItem) {
        val merchantId = item.merchantId
        if (merchantId == null) {
            onMessage("私人来源条目暂不能加入常回购")
            return
        }
        scope.launch {
            runCatching {
                container.trackedItemRepository.stapleFromPantry(merchantId, item.itemName)
            }
                .onSuccess { onMessage("已加入常回购「${it.itemName}」") }
                .onFailure { onMessage(it.message ?: "加入常回购失败") }
        }
    }

    fun launchReplenishment(entry: ReplenishmentEntry) {
        val profile = merchants().firstOrNull { it.merchant.id == entry.tracked.merchantId }
        if (profile != null && profile.preferredChannel != null) {
            guide.launchPreferred(profile, skipGuide = copyGuideDirectJump)
        } else {
            onNavigateToMerchantDetail(entry.tracked.merchantId)
        }
    }

    fun setSpaceStatus(storage: PantryStorageType, status: PantrySpaceStatus) {
        scope.launch {
            runCatching { container.preferencesRepository.setPantrySpaceStatus(storage, status) }
                .onFailure { onMessage(it.message ?: "更新空间状态失败") }
        }
    }

    fun setSpaceCap(storage: PantryStorageType, cap: Int?) {
        scope.launch {
            runCatching { container.preferencesRepository.setPantrySoftItemCap(storage, cap) }
                .onFailure { onMessage(it.message ?: "保存件数上限失败") }
        }
    }

    fun setSpaceNote(storage: PantryStorageType, note: String?) {
        scope.launch {
            runCatching { container.preferencesRepository.setPantryCapacityNote(storage, note) }
                .onFailure { onMessage(it.message ?: "保存容积备注失败") }
        }
    }
}

@Composable
fun rememberPantryTrackedHost(
    container: AppContainer,
    merchants: List<MerchantProfile>,
    guide: ChannelGuideCoordinator,
    copyGuideDirectJump: Boolean,
    onMessage: (String) -> Unit,
    onPrefillMeal: (MealRecordDraft) -> Unit,
    onNavigateToMealRecord: (String) -> Unit,
    onNavigateToMerchantDetail: (String) -> Unit,
): PantryTrackedHost {
    val scope = rememberCoroutineScope()
    val stockState = container.pantryRepository.observeStock()
        .collectAsState(initial = emptyList())
    val depletedState = container.pantryRepository.observeDepleted()
        .collectAsState(initial = emptyList())
    val urgentState = container.pantryRepository.observeUrgentStock()
        .collectAsState(initial = emptyList())
    val importedOrderIdsState = container.pantryRepository.observeImportedOrderIds()
        .collectAsState(initial = emptySet())
    val replenishmentState = container.replenishmentListProvider.observeReplenishmentList()
        .collectAsState(initial = emptyList())
    val spaceSnapshotState = container.pantrySpaceInflightService.observeSnapshot()
        .collectAsState(initial = PantrySpaceSnapshot(zones = emptyList(), inflightOrders = emptyList()))

    val latestMerchants = rememberUpdatedState(merchants)
    val latestMessage = rememberUpdatedState(onMessage)
    val latestPrefillMeal = rememberUpdatedState(onPrefillMeal)
    val latestNavigateMeal = rememberUpdatedState(onNavigateToMealRecord)
    val latestNavigateMerchant = rememberUpdatedState(onNavigateToMerchantDetail)

    return remember(container, guide, copyGuideDirectJump, scope) {
        PantryTrackedHost(
            container = container,
            merchants = { latestMerchants.value },
            guide = guide,
            copyGuideDirectJump = copyGuideDirectJump,
            scope = scope,
            onMessage = { latestMessage.value(it) },
            onPrefillMeal = { latestPrefillMeal.value(it) },
            onNavigateToMealRecord = { latestNavigateMeal.value(it) },
            onNavigateToMerchantDetail = { latestNavigateMerchant.value(it) },
            stockState = stockState,
            depletedState = depletedState,
            urgentState = urgentState,
            importedOrderIdsState = importedOrderIdsState,
            replenishmentState = replenishmentState,
            spaceSnapshotState = spaceSnapshotState,
        )
    }
}
