package com.campuseats.testutil

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.ui.theme.CampusEatsTheme

/**
 * Mounts a full screen (such as a Scaffold or LazyColumn screen) inside [CampusEatsTheme].
 * Do NOT wrap Scaffold screens in verticalScroll; use [setScrollableThemedContent] only for bare sections.
 */
fun ComposeContentTestRule.setThemedContent(content: @Composable () -> Unit) {
    setContent {
        CampusEatsTheme {
            content()
        }
    }
}

/**
 * Mounts a non-scrolling section composable inside a verticalScroll Column and [CampusEatsTheme].
 */
fun ComposeContentTestRule.setScrollableThemedContent(content: @Composable () -> Unit) {
    setContent {
        CampusEatsTheme {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                content()
            }
        }
    }
}

/**
 * Scrolls to a tagged node when inside a scrollable container and clicks it.
 */
fun ComposeContentTestRule.scrollAndClickTag(tag: String) {
    onNodeWithTag(tag).performScrollTo().performClick()
}

/**
 * Robolectric-friendly wait helper that pumps [waitForIdle] between polls.
 */
fun ComposeContentTestRule.waitForNode(
    matcher: SemanticsMatcher,
    useUnmergedTree: Boolean = false,
    timeoutMillis: Long = 3_000L,
) {
    val deadline = System.nanoTime() + timeoutMillis * 1_000_000L
    while (System.nanoTime() < deadline) {
        waitForIdle()
        if (onAllNodes(matcher, useUnmergedTree).fetchSemanticsNodes().isNotEmpty()) {
            return
        }
        Thread.sleep(25L)
    }
    waitForIdle()
    check(onAllNodes(matcher, useUnmergedTree).fetchSemanticsNodes().isNotEmpty()) {
        "Timed out after ${timeoutMillis}ms waiting for semantics node: ${matcher.description}"
    }
}
