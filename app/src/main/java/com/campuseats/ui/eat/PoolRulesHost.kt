package com.campuseats.ui.eat

import androidx.compose.runtime.Composable
import com.campuseats.core.AppContainer
import com.campuseats.storage.UserPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun PoolRulesHost(
    container: AppContainer,
    scope: CoroutineScope,
    dailyHost: DailyRecommendationHost,
    preferences: UserPreferences,
    onDismiss: () -> Unit,
) {
    fun updatePoolPolicy(policy: com.campuseats.storage.RecommendationPoolPolicy) {
        scope.launch {
            container.preferencesRepository.updatePoolPolicy(policy)
            // 规则变更后立即失效缓存并重算推荐候选。
            dailyHost.markDirty()
            dailyHost.coordinator.load(forceRefresh = true)
        }
    }

    RecommendationPoolRulesSheet(
        policy = preferences.poolPolicy,
        onUpdate = ::updatePoolPolicy,
        onDismiss = onDismiss,
    )
}
