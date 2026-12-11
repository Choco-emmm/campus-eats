package com.campuseats.storage

import com.campuseats.core.Money
import com.campuseats.order.OrderPrefill

/**
 * 囤货截图批量录入对话框中可勾选 / 微调的单行商品草稿。
 * 温区、生产日期与到期日逐件独立保留，批量操作只作用于勾选行。
 */
data class PantryImportRow(
    val selected: Boolean = true,
    val name: String,
    val quantityText: String,
    val unit: String,
    val priceText: String,
    val storageType: PantryStorageType,
    val producedOn: Int? = null,
    val expiresOn: Int? = null,
)

/**
 * 识别结果按商品逐行预填：品名 / 实收数量 / 单位 / 参考单价进表单；
 * 价格看不清或缺失时留空，绝不编造单价。
 */
fun pantryImportRowsFromPrefill(
    prefill: OrderPrefill,
    defaultStorageType: PantryStorageType = PantryStorageType.FRIDGE,
): List<PantryImportRow> = prefill.items.map { item ->
    PantryImportRow(
        name = item.name,
        quantityText = item.quantity.coerceAtLeast(1).toString(),
        unit = "份",
        priceText = if (item.unitPriceCents > 0) Money.formatYuanPlain(item.unitPriceCents) else "",
        storageType = defaultStorageType,
    )
}

/**
 * 批量入库前校验：只收录勾选行；返回待写入草稿与逐条错误信息。
 * 校验期不写库，全部通过后由仓储在单个事务内整体写入；取消或校验失败都不产生囤货条目。
 */
fun buildPantryImportDrafts(
    merchantId: String?,
    rows: List<PantryImportRow>,
): Pair<List<PantryItemDraft>, List<String>> {
    val drafts = mutableListOf<PantryItemDraft>()
    val errors = mutableListOf<String>()
    rows.forEachIndexed { index, row ->
        if (!row.selected) return@forEachIndexed
        val cleanedName = row.name.trim()
        val qty = row.quantityText.trim().toIntOrNull()
        when {
            cleanedName.isEmpty() -> errors += "第 ${index + 1} 条品名不能为空"
            qty == null || qty <= 0 -> errors += "第 ${index + 1} 条数量需大于 0"
            else -> drafts += PantryItemDraft(
                merchantId = merchantId,
                itemName = cleanedName,
                quantity = qty,
                unit = row.unit.trim().ifEmpty { "份" },
                storageType = row.storageType,
                producedOnEpochDay = row.producedOn,
                expiresOnEpochDay = row.expiresOn,
                referencePriceCents = Money.parseYuanToCents(row.priceText),
            )
        }
    }
    return drafts to errors
}
