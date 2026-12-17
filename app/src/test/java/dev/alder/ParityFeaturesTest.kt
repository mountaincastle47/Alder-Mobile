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

    @Test
    fun streamPickingPrioritizesAccurateEpisodeTitleAndCachedDebridWithCustomSortOrders() {
        val device = Device(height = 2160, hdr = true, dolbyVision = true, hevc = true, av1 = true)
        fun mk(desc: String, url: String, sizeGb: Long, fname: String? = null) = Stream(
            title = desc,
            description = desc,
            url = url,
            headers = emptyMap(),
            size = sizeGb * 1_073_741_824L,
            filename = fname ?: desc,
            bingeGroup = null,
            torrent = null,
        )
        val wrongShow = mk("[RD+] Different.Show.S01E01.2160p", "https://d/wrong-show", 20)
        val wrongEp = mk("[RD+] Love.Death.and.Robots.S02E01.2160p", "https://d/wrong-ep", 12)
        val uncached = mk("[RD download] Love.Death.and.Robots.S01E01.2160p", "https://d/uncached", 15)
        val sample = mk("[RD+] Love.Death.and.Robots.S01E01.SAMPLE.2160p", "https://d/sample", 2)
        val cached1080Huge = mk("[RD+] Love.Death.and.Robots.S01E01.1080p", "https://d/1080-huge", 14)
        val cached4kSmall = mk("[RD+] Love.Death.and.Robots.S01E01.2160p", "https://d/4k-small", 3)
        val cached4kLarge = mk("[RD+] Love.Death.and.Robots.S01E01.2160p", "https://d/4k-large", 8)
        val list = listOf(wrongShow, wrongEp, uncached, sample, cached1080Huge, cached4kSmall, cached4kLarge)

        val qualitySize = StreamsResolver.rank(list, device, 2160, null, null, false, { 0 }, "quality_size", "tt9561862:1:1", "Love, Death & Robots")
        assertEquals("https://d/4k-large", qualitySize.first().url)

        val sizeQuality = StreamsResolver.rank(list, device, 2160, null, null, false, { 0 }, "size_quality", "tt9561862:1:1", "Love, Death & Robots")
        assertEquals("https://d/1080-huge", sizeQuality.first().url)

        val qualitySmallest = StreamsResolver.rank(list, device, 2160, null, null, false, { 0 }, "quality_smallest", "tt9561862:1:1", "Love, Death & Robots")
        assertEquals("https://d/4k-small", qualitySmallest.first().url)

        val addonOrder = StreamsResolver.rank(list, device, 2160, null, null, false, { 0 }, "addon_order", "tt9561862:1:1", "Love, Death & Robots")
        assertEquals("https://d/1080-huge", addonOrder.first().url)
    }

    @Test
    fun bingeAndAlwaysAutoSkipPolicySupportsVerifiedOnlyAndAutomaticMode() {
        assertEquals("none", Settings.shouldAutoSkipIntro(alwaysSkip = false, bingeSkip = true, isBinge = false, mode = "verified_only", hasVerifiedIntro = true))
        assertEquals("verified", Settings.shouldAutoSkipIntro(alwaysSkip = false, bingeSkip = true, isBinge = true, mode = "verified_only", hasVerifiedIntro = true))
        assertEquals("verified", Settings.shouldAutoSkipIntro(alwaysSkip = true, bingeSkip = false, isBinge = false, mode = "verified_only", hasVerifiedIntro = true))
        assertEquals("none", Settings.shouldAutoSkipIntro(alwaysSkip = false, bingeSkip = true, isBinge = true, mode = "verified_only", hasVerifiedIntro = false))
        assertEquals("auto", Settings.shouldAutoSkipIntro(alwaysSkip = false, bingeSkip = true, isBinge = true, mode = "verified_and_auto", hasVerifiedIntro = false))
        assertEquals("verified", Settings.shouldAutoSkipIntro(alwaysSkip = true, bingeSkip = false, isBinge = false, mode = "verified_and_auto", hasVerifiedIntro = true))
    }

    @Test
    fun bingeAndAlwaysOutroAutoSkipPolicySupportsVerifiedOnlyAndAutomaticMode() {
        assertEquals("none", Settings.shouldAutoSkipOutro(alwaysSkip = false, bingeSkip = true, isBinge = false, mode = "verified_only", hasVerifiedOutro = true, hasNextEpisode = true))
        assertEquals("verified", Settings.shouldAutoSkipOutro(alwaysSkip = false, bingeSkip = true, isBinge = true, mode = "verified_only", hasVerifiedOutro = true, hasNextEpisode = true))
        assertEquals("verified", Settings.shouldAutoSkipOutro(alwaysSkip = true, bingeSkip = false, isBinge = false, mode = "verified_only", hasVerifiedOutro = true, hasNextEpisode = true))
        assertEquals("none", Settings.shouldAutoSkipOutro(alwaysSkip = false, bingeSkip = true, isBinge = true, mode = "verified_only", hasVerifiedOutro = false, hasNextEpisode = true))
        assertEquals("auto", Settings.shouldAutoSkipOutro(alwaysSkip = false, bingeSkip = true, isBinge = true, mode = "verified_and_auto", hasVerifiedOutro = false, hasNextEpisode = true))
        assertEquals("none", Settings.shouldAutoSkipOutro(alwaysSkip = true, bingeSkip = true, isBinge = true, mode = "verified_and_auto", hasVerifiedOutro = true, hasNextEpisode = false))
        assertEquals(52_800L, Settings.autoOutroWindowMs(1_320_000L))
        assertEquals(30_000L, Settings.autoOutroWindowMs(300_000L))
        assertEquals(90_000L, Settings.autoOutroWindowMs(3_600_000L))
    }
}
