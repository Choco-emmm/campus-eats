package com.campuseats.ui.pantry

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PantryItem
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.SupplyMode

/** 商家详情页库存区块宿主：内嵌当前库存列表，并托管快捷入库表单。 */
@Composable
fun PantryMerchantSectionHost(
    merchantId: String,
    merchants: List<MerchantProfile>,
    items: List<PantryItem>,
    todayEpochDay: Int,
    onConsume: (PantryItem) -> Unit,
    onLogMeal: (PantryItem) -> Unit,
    onSaveDraft: (PantryItemDraft) -> Unit,
    onQuickCreateMerchant: (suspend (String, SupplyMode) -> String?)? = null,
) {
    var showEditor by rememberSaveable { mutableStateOf(false) }

    PantryMerchantSection(
        items = items,
        todayEpochDay = todayEpochDay,
        onConsume = onConsume,
        onAdd = { showEditor = true },
        onLogMeal = onLogMeal,
    )

    if (showEditor) {
        PantryEditorDialog(
            existing = null,
            merchants = merchants,
            todayEpochDay = todayEpochDay,
            initialMerchantId = merchantId,
            onDismiss = { showEditor = false },
            onSave = { draft ->
                onSaveDraft(draft.copy(merchantId = merchantId))
                showEditor = false
            },
            onQuickCreateMerchant = onQuickCreateMerchant,
        )
    }
}
