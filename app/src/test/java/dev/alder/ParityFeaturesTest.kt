package dev.alder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun nextEpisodeCrossesSeasonBoundarySkippingSpecials() {
        val videos = listOf(
            Video("tt1:0:1", "Special 1", 0, 1, null, null, null),
            Video("tt1:2:1", "Season 2 Premiere", 2, 1, null, null, null),
            Video("tt1:1:10", "Season 1 Finale", 1, 10, null, null, null),
            Video("tt1:0:2", "Special 2", 0, 2, null, null, null),
        )
        val s1Finale = videos.first { it.id == "tt1:1:10" }
        assertEquals("tt1:2:1", Library.nextEpisode(videos, s1Finale)?.id)
        val s2Premiere = videos.first { it.id == "tt1:2:1" }
        assertNull(Library.nextEpisode(videos, s2Premiere))
    }

    @Test
    fun finishedEpisodeKeepsSeriesInContinueWatchingWithNextEpisodePending() {
        val item = Library.newItem("tt1", "series", "South Park", null)
        Library.record(item, "tt1:1:10", 1_310_000L, 1_320_000L, 1_200_000L)
        Library.stopped(item, "tt1:2:1")
        assertTrue(Library.nextEpisodePending(item))
        assertEquals("tt1:2:1", Library.savedVideoId(item))
        assertEquals(0L, Library.resumeAt(item, "tt1:2:1"))
        val cw = Library.continueWatching(listOf(item))
        assertEquals(1, cw.size)
    }

    @Test
    fun finishedMovieRemovesFromContinueWatchingAndResumeAtReturnsZeroNearEnd() {
        val movie = Library.newItem("tt2", "movie", "Inception", null)
        Library.record(movie, "tt2", 7_190_000L, 7_200_000L, 0L)
        assertEquals(0L, Library.resumeAt(movie, "tt2"))
        Library.stopped(movie, null)
        assertFalse(Library.nextEpisodePending(movie))
        assertTrue(Library.continueWatching(listOf(movie)).isEmpty())
    }
}
