package com.campuseats.ui.groupbuy

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.setThemedContent
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyActivityEditorSaveReentrancyUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L

    private fun merchantProfile(): MerchantProfile {
        val merchant = Merchant(
            id = "m1",
            name = "线上吐司",
            aliases = emptyList(),
            supplyMode = SupplyMode.ONLINE_BAKERY,
            stance = MerchantStance.TO_EXPLORE,
            noteUrl = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        return MerchantProfile(merchant = merchant, channels = emptyList(), groups = emptyList())
    }

    @Test
    fun saveWhileInFlight_ignoresRepeatedTapsAndSubmitsOnce() {
        val savedDrafts = mutableListOf<GroupBuyActivityDraft>()
        val latch = CompletableDeferred<Unit>()

        rule.setThemedContent {
            GroupBuyActivityEditorScreen(
                merchants = listOf(merchantProfile()),
                existing = null,
                zoneId = zone,
                nowEpochMillis = now,
                onBack = {},
                onSave = { draft ->
                    savedDrafts += draft
                    latch.await()
                },
            )
        }

        rule.onNodeWithTag("save_activity_button").performClick()
        rule.waitForIdle()
        // 首次保存仍在异步进行中：重复点击不得再提交一场活动。
        rule.onNodeWithTag("save_activity_button").performClick()
        rule.waitForIdle()

        assertThat(savedDrafts).hasSize(1)
        latch.complete(Unit)
    }
}
