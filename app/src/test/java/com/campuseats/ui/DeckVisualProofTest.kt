package com.campuseats.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.campuseats.recommend.Recommendation
import com.campuseats.recommend.RecommendationFilters
import com.campuseats.recommend.RecommendationReason
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.CustomGroup
import com.campuseats.storage.MealInsights
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MealSlot
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.StanceSuggestion
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.waitForText
import com.campuseats.ui.eat.EatDecisionSection
import com.campuseats.ui.meal.MealRecordEditorScreen
import com.campuseats.ui.meal.MerchantRecordsSection
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalView
import com.campuseats.ui.theme.CampusEatsTheme
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class DeckVisualProofTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L

    private fun profile(
        id: String,
        name: String,
        stance: MerchantStance = MerchantStance.TO_EXPLORE,
        groups: List<CustomGroup> = emptyList(),
        channels: List<ChannelEntry> = emptyList(),
    ): MerchantProfile = MerchantProfile(
        merchant = Merchant(
            id = id,
            name = name,
            aliases = emptyList(),
            supplyMode = SupplyMode.DELIVERY,
            stance = stance,
            noteUrl = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        ),
        channels = channels,
        groups = groups,
    )

    private fun rec(
        profile: MerchantProfile,
        reasons: List<RecommendationReason>,
        referencePriceCents: Long? = null,
    ) = Recommendation(
        profile = profile,
        score = 1.0,
        reasons = reasons,
        lastEatenAtEpochMillis = null,
        referencePriceCents = referencePriceCents,
        recentGoodCount = 0,
        urgentCutoffAtEpochMillis = null,
    )


    @Test
    fun flipCard_visualProof() {
        val stores = listOf(profile("a", "小麦卷饼"), profile("b", "稻香食堂"), profile("c", "山茶小馆"))
        val cards = stores.map { rec(it, listOf(RecommendationReason.NeverEaten)) }
        lateinit var view: View
        var dark by mutableStateOf(false)
        composeRule.setContent {
            view = LocalView.current
            CampusEatsTheme(darkTheme = dark) {
                Column(Modifier.background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState())) {
                    EatDecisionSection(cards, emptyList(), RecommendationFilters(), stores, {}, {}, {}, {}, {})
                }
            }
        }
        fun capture(name: String) {
            composeRule.waitForIdle()
            composeRule.runOnIdle {
                val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                val target = File("build/reports/deck/$name.png")
                target.parentFile.mkdirs()
                target.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                bitmap.recycle()
            }
        }
        capture("light-first")
        composeRule.onNodeWithTag("eat_next_button").performClick()
        composeRule.waitForText("稻香食堂").assertIsDisplayed()
        capture("light-second")
        composeRule.runOnIdle { dark = true }
        capture("dark-second")
        composeRule.onNodeWithTag("eat_next_button").performClick()
        composeRule.waitForText("山茶小馆").assertIsDisplayed()
        capture("dark-third")
    }
}
