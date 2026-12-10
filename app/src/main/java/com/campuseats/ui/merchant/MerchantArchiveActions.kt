package com.campuseats.ui.merchant

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.campuseats.storage.MerchantProfile

/**
 * 归档二次确认：归档只让商家退出列表 / 推荐 / 采购候选，
 * 开团活动、跟团订单、用餐记录、囤货条目与发团来源仍按原商家保留。
 */
@Composable
fun MerchantArchiveConfirmDialog(
    merchantName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("merchant_archive_confirm_dialog"),
        title = { Text("归档商家") },
        text = {
            Text(
                "归档后「$merchantName」会从商家列表、推荐与采购候选中移出，" +
                    "已有的开团活动、跟团订单、用餐记录与囤货条目仍按原商家保留，" +
                    "之后可在「含已归档」筛选里恢复。",
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("merchant_archive_confirm_button"),
            ) {
                Text("归档")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("merchant_archive_cancel_button"),
            ) {
                Text("取消")
            }
        },
    )
}

/**
 * 面板内极简新建后的「当场撤回」状态：新建成功即挂起一个待确认的误建商家，
 * 用户确认撤回即按归档处理（不物理删除，历史与后续恢复都不受影响）。
 */
class MerchantQuickCreateRetractionState {

    var pending by mutableStateOf<MerchantProfile?>(null)
        private set

    fun onCreated(profile: MerchantProfile) {
        pending = profile
    }

    fun clear() {
        pending = null
    }
}

@Composable
fun rememberMerchantQuickCreateRetractionState(): MerchantQuickCreateRetractionState =
    remember { MerchantQuickCreateRetractionState() }

/**
 * 撤回提示宿主：挂在根部壳层，面板内快建后立即弹出，避免误建商家先混进列表与候选池。
 * 撤回动作由调用方执行归档，本组件只负责提示与状态清理。
 */
@Composable
fun MerchantQuickCreateRetractionHost(
    state: MerchantQuickCreateRetractionState,
    onRetract: (merchantId: String) -> Unit,
) {
    val pending = state.pending ?: return
    AlertDialog(
        onDismissRequest = { state.clear() },
        modifier = Modifier.testTag("quick_create_retract_dialog"),
        title = { Text("刚新建的商家") },
        text = {
            Text(
                "「${pending.merchant.name}」已在面板内新建。若名称或供给形态填错，可当场撤回；" +
                    "撤回会把该商家归档，历史记录保留，之后也能在「含已归档」筛选里恢复。",
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    val merchantId = pending.merchant.id
                    state.clear()
                    onRetract(merchantId)
                },
                modifier = Modifier.testTag("quick_create_retract_confirm"),
            ) {
                Text("撤回（归档）")
            }
        },
        dismissButton = {
            TextButton(
                onClick = { state.clear() },
                modifier = Modifier.testTag("quick_create_retract_keep"),
            ) {
                Text("保留")
            }
        },
    )
}
