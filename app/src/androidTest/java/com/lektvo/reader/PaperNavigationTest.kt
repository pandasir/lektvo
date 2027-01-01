package com.lektvo.reader

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class PaperNavigationTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun tabsAndReturn() {
        for (name in listOf("拾遗", "我的", "我的", "搜书", "书架")) {
            ui.onAllNodesWithText(name).onLast().performClick()
            ui.waitForIdle()
            ui.onAllNodesWithText(name).onLast().assertIsSelected()
        }
        ui.onAllNodesWithText("拾遗").onLast().performClick()
        ui.waitForIdle()
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onAllNodesWithText("书架").onLast().assertIsSelected()
    }

    @Test fun discoverSwitchesBetweenSearchAndSubscriptionsWhileKeepingTabSelected() {
        ui.onAllNodesWithText("搜书").onLast().performClick()
        ui.waitForIdle()
        ui.onAllNodesWithText("搜书").onLast().assertIsSelected()

        ui.onAllNodesWithText("订阅").onFirst().performClick()
        ui.waitForIdle()
        // 切到订阅页签时，底栏「搜书」依然保持选中态且可切回其他一级页面
        ui.onAllNodesWithText("搜书").onLast().assertIsSelected()

        ui.onAllNodesWithText("我的").onLast().performClick()
        ui.waitForIdle()
        ui.onAllNodesWithText("我的").onLast().assertIsSelected()

        // 切回搜书入口仍恢复到刚才的「订阅」页签
        ui.onAllNodesWithText("搜书").onLast().performClick()
        ui.waitForIdle()
        ui.onAllNodesWithText("搜书").onLast().assertIsSelected()
    }

    @Test fun importLinkConsumedOnce() {
        val container = (ui.activity.application as LektvoApp).container
        ui.runOnIdle { container.offerLegadoLink("legado://import/bookSource") }
        ui.waitUntil(5000) { ui.onAllNodesWithText("导入书源").fetchSemanticsNodes().isNotEmpty() }
        ui.waitForIdle()
        assertNull(container.legadoLink.value)
        ui.onNodeWithContentDescription("返回").performClick()
        ui.waitForIdle()
        ui.onAllNodesWithText("书架").onLast().assertIsSelected()
    }

    @Test fun nurtureNotificationConsumedOnce() {
        val container = (ui.activity.application as LektvoApp).container
        ui.runOnIdle { container.offerOpenBook("nonexistent-book-id") }
        ui.waitUntil(5000) { container.openBookId.value == null }
        ui.waitForIdle()
        assertNull(container.openBookId.value)
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
        ui.onAllNodesWithText("书架").onLast().assertIsSelected()
    }
}
