package com.campuseats.ui.share

/**
 * 仅系统分享旧链路 / 测试直挂：生产入口已由 [com.campuseats.capture.SmartCaptureRouter]
 * 接管（智能捕获路由 + 各类型导入页），本屏与旧的 `share/import` 路由不再有生产导航入口；
 * 保留供既有 UI 测试直接挂载，勿在新链路中再接线。
 */

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.capture.SharedChannelCandidate
import com.campuseats.storage.MerchantProfile

/**
 * 系统分享导入确认页：把分享文本里的渠道入口挂到已有商家，或一键新建商家。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ShareImportScreen(
    sharedText: String,
    candidates: List<SharedChannelCandidate>,
    merchants: List<MerchantProfile>,
    onBack: () -> Unit,
    onAttachToMerchant: (SharedChannelCandidate, String) -> Unit,
    onCreateMerchant: (SharedChannelCandidate, String) -> Unit,
) {
    val nameDrafts = remember(candidates) {
        mutableStateMapOf<String, String>().apply {
            candidates.forEach { candidate ->
                put(candidate.rawTarget, candidate.candidateMerchantName.orEmpty())
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    Text("导入分享的商家", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("share_list"),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    text = "从美团 / 淘宝闪购 / 微店 / 微信小程序分享过来的链接或口令会落在这里，选一家现有商家挂上渠道入口，或直接新建商家。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (candidates.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("没有识别到可导入的渠道入口", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "分享内容里没有找到美团 / 淘宝闪购 / 微店 / 微信小程序的链接或口令。原文如下，可手动复制到商家编辑页：",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = sharedText.take(300),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.testTag("share_raw_text"),
                            )
                        }
                    }
                }
            }

            items(candidates, key = { "${it.platform.name}-${it.rawTarget}" }) { candidate ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("share_candidate_${candidate.rawTarget.hashCode()}"),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = candidate.platform.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (candidate.isCode) "口令" else "链接",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = candidate.rawTarget,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = nameDrafts[candidate.rawTarget].orEmpty(),
                            onValueChange = { nameDrafts[candidate.rawTarget] = it },
                            label = { Text("新建商家的名字") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("share_new_name_${candidate.rawTarget.hashCode()}"),
                        )
                        FilledTonalButton(
                            onClick = { onCreateMerchant(candidate, nameDrafts[candidate.rawTarget].orEmpty()) },
                            modifier = Modifier.testTag("share_create_${candidate.rawTarget.hashCode()}"),
                        ) {
                            Text("一键新建商家")
                        }

                        if (merchants.isEmpty()) {
                            Text(
                                text = "还没有可挂载的商家，先用上面的「一键新建商家」。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text("挂到已有商家", style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                merchants.forEach { profile ->
                                    OutlinedButton(
                                        onClick = { onAttachToMerchant(candidate, profile.merchant.id) },
                                        modifier = Modifier.testTag(
                                            "share_attach_${candidate.rawTarget.hashCode()}_${profile.merchant.id}"
                                        ),
                                    ) {
                                        Text(profile.merchant.name)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
