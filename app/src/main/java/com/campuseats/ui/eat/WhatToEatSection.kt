package com.campuseats.ui.eat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.recommend.Recommendation
import com.campuseats.recommend.RecommendationFilters
import com.campuseats.storage.CustomGroup
import com.campuseats.storage.MerchantProfile

/**
 * 今日行动台第 ④ 区「下一顿吃什么」独立宿主：
 * 上半区是翻牌决策卡（[EatDecisionSection]），下半区是 AI 每日推荐（[dailySection]）。
 *
 * [rulesAction] 为「推荐候选池规则」快捷配置预留的右上角槽位：规则准入改造（后续工单）
 * 只需要把配置入口挂进这个槽位，不需要再拆本宿主或动翻牌 / 推荐内部实现。
 */
@Composable
fun WhatToEatSection(
    targetLabel: String = "下一顿",
    recommendations: List<Recommendation>,
    groups: List<CustomGroup>,
    filters: RecommendationFilters,
    merchants: List<MerchantProfile>,
    onFiltersChange: (RecommendationFilters) -> Unit,
    onLaunch: (MerchantProfile) -> Unit,
    onOpenMerchant: (String) -> Unit,
    onAddMerchant: () -> Unit,
    onOpenMerchantList: () -> Unit,
    dailySection: @Composable () -> Unit,
    rulesAction: @Composable () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("what_to_eat_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "$targetLabel 吃什么",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            rulesAction()
        }
        EatDecisionSection(
            recommendations = recommendations,
            groups = groups,
            filters = filters,
            merchants = merchants,
            onFiltersChange = onFiltersChange,
            onLaunch = onLaunch,
            onOpenMerchant = onOpenMerchant,
            onAddMerchant = onAddMerchant,
            onOpenMerchantList = onOpenMerchantList,
        )
        dailySection()
    }
}
