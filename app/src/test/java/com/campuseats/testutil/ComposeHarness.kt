package com.campuseats.testutil

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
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
 *
 * 默认 10 秒：CI 的 2 核 runner 上，Room Flow 首帧 / 跨页传参渲染经常晚于 3 秒，
 * 3 秒会把「还没渲染」读成「不存在」。只在超时时间上放宽，匹配条件与断言强度不变。
 */
fun ComposeContentTestRule.waitForNode(
    matcher: SemanticsMatcher,
    useUnmergedTree: Boolean = false,
    timeoutMillis: Long = 10_000L,
) {
    waitForCondition(matcher.description, timeoutMillis) {
        onAllNodes(matcher, useUnmergedTree).fetchSemanticsNodes().isNotEmpty()
    }
}

/** Wait for a compound postcondition without losing Robolectric's main-loop pumping. */
fun ComposeContentTestRule.waitForCondition(
    description: String,
    timeoutMillis: Long = 10_000L,
    ready: () -> Boolean,
) {
    val deadline = System.nanoTime() + timeoutMillis * 1_000_000L
    while (System.nanoTime() < deadline) {
        waitForIdle()
        if (ready()) {
            return
        }
        Thread.sleep(25L)
    }
    waitForIdle()
    check(ready()) {
        "Timed out after ${timeoutMillis}ms waiting for $description"
    }
}

/** [waitForNode] 的 testTag 简写，供「数据驱动的区块晚于点击才渲染」的场景使用。 */
fun ComposeContentTestRule.waitForTag(
    tag: String,
    timeoutMillis: Long = 10_000L,
): SemanticsNodeInteraction {
    val matcher = hasTestTag(tag)
    waitForNode(matcher, timeoutMillis = timeoutMillis)
    return onNode(matcher)
}

/** [waitForNode] 的文本简写。 */
fun ComposeContentTestRule.waitForText(
    text: String,
    timeoutMillis: Long = 10_000L,
): SemanticsNodeInteraction {
    val matcher = hasText(text)
    waitForNode(matcher, timeoutMillis = timeoutMillis)
    return onNode(matcher)
}
