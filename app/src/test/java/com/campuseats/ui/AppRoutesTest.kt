package com.campuseats.ui

import android.net.Uri
import com.campuseats.storage.SupplyMode
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppRoutesTest {
    @Test
    fun merchantCreationDefaultsToDeliveryAndHonorsExplicitSupplyMode() {
        assertThat(AppRoutes.newMerchant()).isEqualTo("merchant/new?supplyMode=DELIVERY")
        assertThat(AppRoutes.newMerchant(SupplyMode.CAMPUS_GROUP_MEAL))
            .isEqualTo("merchant/new?supplyMode=CAMPUS_GROUP_MEAL")
    }

    @Test
    fun merchantActivityAndPriceCheckRoutesKeepTheirIdsAndEditPaths() {
        assertThat(AppRoutes.merchantDetail("m-1")).isEqualTo("merchant/m-1")
        assertThat(AppRoutes.merchantEdit("m-1")).isEqualTo("merchant/m-1/edit")
        assertThat(AppRoutes.newGroupActivity()).isEqualTo("groupbuy/new")
        assertThat(AppRoutes.groupActivityDetail("g-2")).isEqualTo("groupbuy/g-2")
        assertThat(AppRoutes.editGroupActivity("g-2")).isEqualTo("groupbuy/g-2/edit")
        assertThat(AppRoutes.priceCheckEdit("p-3")).isEqualTo("pricecheck/p-3/edit")
    }

    @Test
    fun mealCreationAndEditDistinguishBoundAndUnboundRecords() {
        assertThat(AppRoutes.newMealRecord("m-1")).isEqualTo("meal/new?merchantId=m-1")
        assertThat(AppRoutes.newUnboundMealRecord()).isEqualTo("meal/new/unbound")
        assertThat(AppRoutes.editMealRecord("r-4", "m-1")).isEqualTo("meal/r-4/edit?merchantId=m-1")
        for (missing in listOf(null, "", "  ")) {
            assertThat(AppRoutes.editMealRecord("r-4", missing)).isEqualTo("meal/r-4/edit")
        }
    }

    @Test
    fun imageUriRoutesKeepTheUriAsTheOnlyQueryParameter() {
        val imageUri = "content://com.example.provider/餐 单+%2F?name=午&meal=1#图片"
        val routes = mapOf(
            "capture/meal" to AppRoutes.mealCapture(imageUri),
            "capture/groupbuy" to AppRoutes.groupCapture(imageUri),
            "pantry/import" to AppRoutes.pantryImport(imageUri),
            "group-list/import" to AppRoutes.groupListImport(imageUri),
        )
        for ((path, route) in routes) {
            val parsed = Uri.parse(route)
            assertThat(parsed.path).isEqualTo(path)
            assertThat(parsed.queryParameterNames).containsExactly("uri")
            assertThat(parsed.getQueryParameters("uri")).containsExactly(imageUri)
            assertThat(parsed.fragment).isNull()
            assertThat(parsed.getQueryParameter("uri")).isEqualTo(imageUri)
        }
    }
}
