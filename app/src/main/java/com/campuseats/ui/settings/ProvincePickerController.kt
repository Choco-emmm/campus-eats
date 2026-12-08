package com.campuseats.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.campuseats.core.ProvinceLocatorPort
import com.campuseats.delivery.DeliveryEtaEstimator
import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 默认收货省份选择协调器：持有弹窗草稿 / 提示 / 定位状态与定位编排，
 * 根壳层只负责装配与弹窗挂载，不再内联省份弹窗状态。
 */
class ProvincePickerController internal constructor(
    private val locator: ProvinceLocatorPort,
    private val preferences: UserPreferencesRepository,
    private val scope: CoroutineScope,
    private val onMessage: (String) -> Unit,
) {
    var dialogOpen by mutableStateOf(false)
        private set
    var draft by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var locating by mutableStateOf(false)
        private set

    fun open(current: String?) {
        draft = current
        message = null
        dialogOpen = true
    }

    fun select(value: String?) {
        draft = value
    }

    fun locate() {
        scope.launch {
            locating = true
            val raw = locator.locateProvince()
            locating = false
            val normalized = DeliveryEtaEstimator.provinceOf(raw)
            if (normalized != null) {
                draft = normalized
                message = "已定位到：$normalized"
            } else {
                message = "定位失败，请从列表手动选择省份"
            }
        }
    }

    fun onPermissionDenied() {
        message = "未授权定位，仍可从列表手动选择省份"
    }

    fun save() {
        scope.launch {
            preferences.setDefaultProvince(draft)
            dialogOpen = false
            onMessage(draft?.let { "默认收货省份已设为 $it" } ?: "已清空默认收货省份")
        }
    }

    fun dismiss() {
        dialogOpen = false
    }
}

@Composable
fun rememberProvincePickerController(
    locator: ProvinceLocatorPort,
    preferences: UserPreferencesRepository,
    scope: CoroutineScope,
    onMessage: (String) -> Unit,
): ProvincePickerController {
    val latestMessage by rememberUpdatedState(onMessage)
    return remember(locator, preferences, scope) {
        ProvincePickerController(locator, preferences, scope) { latestMessage(it) }
    }
}
