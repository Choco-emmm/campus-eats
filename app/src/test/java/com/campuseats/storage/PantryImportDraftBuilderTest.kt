package com.campuseats.storage

import com.campuseats.order.OrderPrefill
import com.campuseats.order.OrderPrefillItem
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** 截图识别批量入库的草稿建模：逐行预填、勾选过滤、校验与日期 / 单价归一化（纯 JVM）。 */
class PantryImportDraftBuilderTest {

    private fun prefill(vararg items: OrderPrefillItem) = OrderPrefill(items = items.toList())

    @Test
    fun prefill_mapsNameQuantityUnitAndPrice_perRow() {
        val rows = pantryImportRowsFromPrefill(
            prefill(
                OrderPrefillItem("贝果", quantity = 2, unitPriceCents = 1200),
                OrderPrefillItem("吐司", quantity = 1, unitPriceCents = 0),
            ),
        )

        assertThat(rows).hasSize(2)
        assertThat(rows[0].name).isEqualTo("贝果")
        assertThat(rows[0].quantityText).isEqualTo("2")
        assertThat(rows[0].unit).isEqualTo("份")
        assertThat(rows[0].priceText).isEqualTo("12.00")
        // 看不清 / 缺失的单价留空，绝不编造。
        assertThat(rows[1].priceText).isEmpty()
    }

    @Test
    fun uncheckedRow_isExcluded_fromDrafts() {
        val rows = pantryImportRowsFromPrefill(
            prefill(
                OrderPrefillItem("贝果", quantity = 2, unitPriceCents = 1200),
                OrderPrefillItem("吐司", quantity = 1, unitPriceCents = 800),
            ),
        ).mapIndexed { index, row -> row.copy(selected = index != 1) }

        val (drafts, errors) = buildPantryImportDrafts("merchant-1", rows)

        assertThat(errors).isEmpty()
        assertThat(drafts).hasSize(1)
        assertThat(drafts.single().itemName).isEqualTo("贝果")
    }

    @Test
    fun blankName_reportsError_andProducesNoDraft() {
        val rows = listOf(
            PantryImportRow(
                name = "   ",
                quantityText = "1",
                unit = "份",
                priceText = "",
                storageType = PantryStorageType.FRIDGE,
            ),
        )

        val (drafts, errors) = buildPantryImportDrafts("merchant-1", rows)

        assertThat(drafts).isEmpty()
        assertThat(errors).hasSize(1)
        assertThat(errors.single()).contains("品名")
    }

    @Test
    fun nonPositiveQuantity_reportsError() {
        val rows = listOf(
            PantryImportRow(
                name = "贝果",
                quantityText = "0",
                unit = "份",
                priceText = "",
                storageType = PantryStorageType.FRIDGE,
            ),
        )

        val (drafts, errors) = buildPantryImportDrafts("merchant-1", rows)

        assertThat(drafts).isEmpty()
        assertThat(errors).hasSize(1)
        assertThat(errors.single()).contains("数量")
    }

    @Test
    fun blankPriceText_parsesToNullReferencePrice() {
        val rows = listOf(
            PantryImportRow(
                name = "面包",
                quantityText = "1",
                unit = "份",
                priceText = "",
                storageType = PantryStorageType.FRIDGE,
            ),
        )

        val (drafts, errors) = buildPantryImportDrafts("merchant-1", rows)

        assertThat(errors).isEmpty()
        assertThat(drafts.single().referencePriceCents).isNull()
    }

    @Test
    fun producedAndExpiryDates_areCarriedIntoDraft() {
        val rows = listOf(
            PantryImportRow(
                name = "碱水面包",
                quantityText = "3",
                unit = "袋",
                priceText = "15.00",
                storageType = PantryStorageType.FREEZER,
                producedOn = 19_000,
                expiresOn = 19_020,
            ),
        )

        val (drafts, errors) = buildPantryImportDrafts("merchant-1", rows)

        assertThat(errors).isEmpty()
        val draft = drafts.single()
        assertThat(draft.producedOnEpochDay).isEqualTo(19_000)
        assertThat(draft.expiresOnEpochDay).isEqualTo(19_020)
        assertThat(draft.referencePriceCents).isEqualTo(1500)
    }

    @Test
    fun blankUnit_fallsBackToFenAndNameTrimmed() {
        val rows = listOf(
            PantryImportRow(
                name = "  吐司  ",
                quantityText = "1",
                unit = "",
                priceText = "",
                storageType = PantryStorageType.FRIDGE,
            ),
        )

        val (drafts, errors) = buildPantryImportDrafts("merchant-1", rows)

        assertThat(errors).isEmpty()
        val draft = drafts.single()
        assertThat(draft.itemName).isEqualTo("吐司")
        assertThat(draft.unit).isEqualTo("份")
    }
}
