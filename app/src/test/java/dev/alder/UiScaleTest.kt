package dev.alder

import org.junit.Assert.assertEquals
import org.junit.Test

class UiScaleTest {
    @Test
    fun exposesWindowsScaleSteps() {
        assertEquals(listOf(75, 85, 100, 125, 150, 175, 200, 225), Settings.UI_SCALE_STEPS)
    }

    @Test
    fun normalizesAndClampsOutOfRangeValues() {
        assertEquals(75, Settings.normalizeUiScale(40))
        assertEquals(85, Settings.normalizeUiScale(85))
        assertEquals(100, Settings.normalizeUiScale(100))
        assertEquals(150, Settings.normalizeUiScale(150))
        assertEquals(225, Settings.normalizeUiScale(350))
    }
}
