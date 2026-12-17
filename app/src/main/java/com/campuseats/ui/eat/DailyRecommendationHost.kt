package com.campuseats.ui.eat

import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.campuseats.core.AppContainer
import com.campuseats.storage.MealSlot
import com.campuseats.storage.TasteProfile
import com.campuseats.storage.TemporaryStatus

/**
 * 首页 AI 每日推荐状态宿主：装配推荐协调器、生效中临时状态与缓存标脏入口，
 * 把画像 / 推荐编排从 `CampusEatsApp` 下沉到 eat 特征包。
 */
class DailyRecommendationHost(
    val coordinator: DailyRecommendationCoordinator,
    val activeStatuses: List<TemporaryStatus>,
    private val onDirty: () -> Unit,
) {
    fun markDirty() = onDirty()
}

@Composable
fun rememberDailyRecommendationHost(
    container: AppContainer,
    slot: MealSlot? = null,
    targetEpochDay: Long = container.clock.today().toEpochDay(),
): DailyRecommendationHost {
    val tasteProfile by container.tasteProfileRepository.observeProfile()
        .collectAsState(initial = TasteProfile())
    val activeStatuses = remember(tasteProfile) {
        container.tasteProfileRepository.activeStatuses(tasteProfile)
    }
    val coordinator = rememberDailyRecommendationCoordinator(
        runner = { s, demand, force, manual ->
            container.dailyRecommendationService.recommend(
                slot = s,
                oneShotDemand = demand,
                forceRefresh = force,
                manual = manual,
                targetEpochDay = targetEpochDay,
            )
        },
        localRunner = { s -> container.dailyRecommendationService.localFlip(s, targetEpochDay) },
        onDirty = { container.dailyRecommendationService.markCacheDirty() },
        slot = slot,
        recallSnapshot = { container.lastAiRecommendationStore.recall() },
    )
    LaunchedEffect(coordinator, slot, targetEpochDay) {
        val config = container.dailyRecommendationService.currentConfig()
        coordinator.aiAvailable = config.isConfigured && container.networkAvailabilityPort.isOnline()
        coordinator.recallLastAi(container.lastAiRecommendationStore.recall())
        coordinator.load()
    }
    val availability by remember(container) {
        container.dailyRecommendationService.observeAvailability()
    }.collectAsStateWithLifecycle(initialValue = null)
    val displayed = coordinator.result?.availability
    LaunchedEffect(coordinator, availability, displayed, coordinator.loading) {
        if (!coordinator.loading && displayed != null && availability != null && displayed != availability) {
            coordinator.refreshLocal()
        }
    }
    return remember(coordinator, activeStatuses) {
        DailyRecommendationHost(
            coordinator = coordinator,
            activeStatuses = activeStatuses,
            onDirty = { container.dailyRecommendationService.markCacheDirty() },
        )
    }
}
