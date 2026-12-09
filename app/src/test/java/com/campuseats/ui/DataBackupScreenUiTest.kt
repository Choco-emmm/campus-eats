package com.campuseats.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.campuseats.ui.settings.DataBackupScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DataBackupScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun fullBackupDescriptionCoversPantrySpaceAndAutoGenerate() {
        composeRule.setContent {
            DataBackupScreen(
                onBack = {},
                onExportTemplate = {},
                onImportTemplate = {},
                onExportFull = {},
                onImportFull = {},
            )
        }

        composeRule.onNodeWithText("个人全量备份", substring = true).assertIsDisplayed()
        // 描述必须覆盖囤货条目、三温区空间配置与自动生成偏好，而非只罗列旧六项业务记录。
        composeRule.onNodeWithText("囤货条目", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("温区空间配置", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("自动生成偏好", substring = true).assertIsDisplayed()
    }
}
