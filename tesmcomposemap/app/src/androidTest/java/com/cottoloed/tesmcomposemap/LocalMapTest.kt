package com.cottoloed.tesmcomposemap

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

/** The tests never confirm the public OSM connection. */
class LocalMapTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun openingAndDismissingConsentLeavesTheLocalMapInPlace() {
        ui.onNodeWithText("Локальная карта").assertIsDisplayed()
        ui.onNodeWithText("Открыть OpenStreetMap").performClick()
        ui.onNodeWithText("Открыть карту Петербурга?").assertIsDisplayed()
        ui.onNodeWithText("Отмена").performClick()
        ui.onNodeWithText("Локальная карта").assertIsDisplayed()
        ui.onNodeWithText("Остановить и вернуться").assertDoesNotExist()
    }

    @Test fun markerFilterAndLocalErrorRetry() {
        ui.waitUntil(15_000) { ui.onAllNodesWithContentDescription("Мост").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Мост").performClick()
        ui.onNodeWithText("Мост").assertIsDisplayed()
        ui.onNodeWithText("Метки").performClick()
        ui.onNodeWithText("Нажмите на метку").assertIsDisplayed()
        ui.onNodeWithText("Сбой").performScrollTo().performClick()
        ui.waitUntil(15_000) { ui.onAllNodesWithText("Повторить").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Повторить").performClick()
        ui.waitUntil(5_000) { ui.onAllNodesWithText("Повторить").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("Локальная карта").assertIsDisplayed()
    }
}
