package com.campuseats.ui

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.PickupPointDraft
import com.campuseats.storage.PickupPointRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.waitForTag
import com.campuseats.ui.settings.PickupPointsScreen
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PickupPointsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var repository: PickupPointRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        repository = PickupPointRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun host() {
        composeRule.setThemedContent {
            val points by repository.observeAll().collectAsState(initial = emptyList())
            PickupPointsScreen(
                points = points,
                onBack = {},
                onSave = { draft -> runBlocking { repository.upsert(draft) } },
                onDelete = { point -> runBlocking { repository.delete(point.id) } },
                onMoveUp = { point -> runBlocking { repository.moveUp(point.id) } },
                onMoveDown = { point -> runBlocking { repository.moveDown(point.id) } },
            )
        }
    }

    private fun current() = runBlocking { repository.observeAll().first() }

    @Test
    fun emptyState_showsHintWithoutRows() {
        host()

        composeRule.onNodeWithTag("pickup_points_empty").assertIsDisplayed()
        assertThat(current()).isEmpty()
    }

    @Test
    fun add_opensDialogSavesNameAndAliases() {
        host()

        composeRule.onNodeWithTag("pickup_points_add").performClick()
        composeRule.waitForTag("pickup_point_name_input").assertIsDisplayed()
        composeRule.onNodeWithTag("pickup_point_name_input").performTextInput("三饭")
        composeRule.onNodeWithTag("pickup_point_alias_input").performTextInput("三饭自提点")
        composeRule.onNodeWithTag("pickup_point_save_button").performClick()

        val saved = current()
        assertThat(saved).hasSize(1)
        assertThat(saved.single().name).isEqualTo("三饭")
        assertThat(saved.single().aliases).containsExactly("三饭自提点")
    }

    @Test
    fun edit_opensPrefilledDialogAndUpdatesRecord() {
        runBlocking {
            repository.upsert(PickupPointDraft(name = "宿舍", aliases = listOf("宿舍楼下")))
        }
        host()
        val existing = current().single()

        composeRule.onNodeWithTag("pickup_point_edit_${existing.id}").performClick()
        composeRule.waitForTag("pickup_point_name_input").assertIsDisplayed()
        composeRule.onNodeWithTag("pickup_point_alias_input").performTextClearance()
        composeRule.onNodeWithTag("pickup_point_alias_input").performTextInput("南区宿舍")
        composeRule.onNodeWithTag("pickup_point_save_button").performClick()

        val updated = current().single()
        assertThat(updated.name).isEqualTo("宿舍")
        assertThat(updated.aliases).containsExactly("南区宿舍")
    }

    @Test
    fun delete_removesRecord() {
        runBlocking {
            repository.upsert(PickupPointDraft(name = "南门"))
        }
        host()
        val existing = current().single()

        composeRule.onNodeWithTag("pickup_point_delete_${existing.id}").performClick()

        assertThat(current()).isEmpty()
    }

    @Test
    fun moveUpAndDown_reorderRecords() {
        runBlocking {
            repository.upsert(PickupPointDraft(name = "宿舍"))
            repository.upsert(PickupPointDraft(name = "三饭"))
        }
        host()
        val ordered = current()
        assertThat(ordered.map { it.name }).containsExactly("宿舍", "三饭").inOrder()
        val second = ordered[1]

        composeRule.onNodeWithTag("pickup_point_up_${second.id}").performClick()
        assertThat(current().map { it.name }).containsExactly("三饭", "宿舍").inOrder()

        val firstAfter = current().first()
        composeRule.onNodeWithTag("pickup_point_down_${firstAfter.id}").performClick()
        assertThat(current().map { it.name }).containsExactly("宿舍", "三饭").inOrder()
    }
}
