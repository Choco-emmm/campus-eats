package com.campuseats.ui.merchant

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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

/** 面板内极简新建成功后的提示文案：说明可当场撤回，也可稍后在「含已归档」恢复。 */
fun quickCreateRetractionMessage(merchantName: String): String =
    "已新建商家「$merchantName」，可稍后在「含已归档」恢复"

/**
 * 面板内极简新建后的撤回入口：只挂一条带「撤回」动作的 Snackbar，不打断创建流程
 * （派发方在协程里调用，不等用户选择，快建弹窗照常关闭、新商家照常自动选中）。
 * 用户点「撤回」时由调用方把该商家归档：不物理删除，历史与后续恢复都不受影响。
 */
suspend fun SnackbarHostState.showQuickCreateRetraction(
    profile: MerchantProfile,
    onRetract: (merchantId: String) -> Unit,
): SnackbarResult {
    val result = showSnackbar(
        message = quickCreateRetractionMessage(profile.merchant.name),
        actionLabel = "撤回",
        withDismissAction = true,
        duration = SnackbarDuration.Long,
    )
    if (result == SnackbarResult.ActionPerformed) {
        onRetract(profile.merchant.id)
    }
    return result
}
