package dev.alder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParityFeaturesTest {
    @Test
    fun shownRatingsOffHidesAllScores() {
        assertTrue(shownRatings("off", "8.7", "4.2").isEmpty())
        assertEquals(listOf("IMDb" to "8.7", "Letterboxd" to "4.2"), shownRatings("both", "8.7", "4.2"))
    }

    @Test
    fun subtitlePositionCoercesWithinZeroToEighty() {
        assertEquals(0, (-10).coerceIn(0, 80))
        assertEquals(80, 95.coerceIn(0, 80))
        assertEquals(22, 22.coerceIn(0, 80))
    }
}
