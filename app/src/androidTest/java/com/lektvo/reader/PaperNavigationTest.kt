package com.lektvo.reader

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class PaperNavigationTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun tabsAndReturn() {
        for (name in listOf("订阅", "设置", "设置", "搜书", "书架")) {
            ui.onAllNodesWithText(name).onLast().performClick()
            ui.waitForIdle()
            ui.onAllNodesWithText(name).onLast().assertIsSelected()
        }
        ui.onAllNodesWithText("订阅").onLast().performClick()
        ui.waitForIdle()
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onAllNodesWithText("书架").onLast().assertIsSelected()
    }

    @Test fun importLinkConsumedOnce() {
        val container = (ui.activity.application as LektvoApp).container
        ui.runOnIdle { container.offerLegadoLink("legado://import/bookSource") }
        ui.waitUntil(5000) { ui.onAllNodesWithText("导入书源").fetchSemanticsNodes().isNotEmpty() }
        ui.waitForIdle()
        org.junit.Assert.assertNull(container.legadoLink.value)
        ui.onNodeWithContentDescription("返回").performClick()
        ui.waitForIdle()
        ui.onAllNodesWithText("书架").onLast().assertIsSelected()
    }
}
