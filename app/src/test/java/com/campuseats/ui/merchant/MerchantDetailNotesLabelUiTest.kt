package com.campuseats.ui.merchant

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.campuseats.storage.MerchantStance
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.setThemedContent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantDetailNotesLabelUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun merchantNotesTagIsLocalOnly() {
        val base = TestFixtures.merchantProfile(
            id = "m-1",
            name = "家常小馆",
            stance = MerchantStance.TO_EXPLORE,
        )
        val profile = base.copy(merchant = base.merchant.copy(notes = "老板留的暗号"))

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
            )
        }

        composeRule.onNodeWithText("只在本机").assertExists()
    }
}
