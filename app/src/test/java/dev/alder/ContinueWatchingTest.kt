package dev.alder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContinueWatchingTest {
    @Test
    fun shelfAndPlaybackAgreeOnSavedProgress() {
        val movie = entry("movie", "movie", 29_000, 7_560_000)
        val credits = entry("credits", "movie", 90_000, 100_000)
        val shortEpisode = entry("short", "series", 75_000, 100_000)
        val pending = entry("pending", "series", 1, 100_000)
        val unknownDuration = entry("unknown", "series", 31_000, 0)

        assertEquals(listOf(movie, shortEpisode, pending, unknownDuration),
            Library.continueWatching(listOf(movie, credits, shortEpisode, pending, unknownDuration)))
        assertEquals(29_000L, Library.resumeAt(movie, "movie"))
        assertEquals(0L, Library.resumeAt(credits, "credits"))
        assertEquals(75_000L, Library.resumeAt(shortEpisode, "short:1:2"))
        assertEquals(0L, Library.resumeAt(shortEpisode, "short:1:1"))
        assertEquals(0L, Library.resumeAt(pending, "pending:1:2"))
        assertEquals(31_000L, Library.resumeAt(unknownDuration, "unknown:1:2"))

        Library.stopped(credits, null)
        assertEquals(0L, credits.state.optLong("timeOffset"))
    }

    @Test
    fun releaseCheckOnlyAppliesToPendingEpisodes() {
        val pending = entry("pending", "series", 1, 100_000)
        val playing = entry("playing", "series", 12_000, 100_000)
        val checked = mutableListOf<String>()

        val visible = Library.continueWatching(listOf(pending, playing)) { _, videoId ->
            checked += videoId
            true
        }

        assertEquals(listOf("pending:1:2"), checked)
        assertEquals(listOf(playing), visible)
    }

    @Test
    fun episodeLabelsUseNumbersFromStructuredIds() {
        assertEquals(1 to 3, episodeNumbers("tt123:1:3"))
        assertEquals(0 to 2, episodeNumbers("tt123:0:2"))
        assertNull(episodeNumbers("addon:e:eyJzZXJpZXMi"))
        assertNull(episodeNumbers("tt123:1:0"))
        assertNull(episodeNumber(-1, 4))
    }

    @Test
    fun newEpisodeCountCountsAiredEpisodesAfterLastWatched() {
        val videos = listOf(
            Video("s:0:1", "Special", 0, 1, null, null, "2026-01-01"),
            Video("s:1:1", "Pilot", 1, 1, null, null, "2026-01-01"),
            Video("s:1:2", "Second", 1, 2, null, null, "2026-01-08"),
            Video("s:2:1", "Return", 2, 1, null, null, "2026-10-01"),
            Video("s:2:2", "Next", 2, 2, null, null, "2026-10-08"),
            Video("s:2:3", "Future", 2, 3, null, null, "2099-01-01"),
        )
        val isAired: (String?) -> Boolean = { it == null || it < "2026-11-01" }

        val seen = setOf("s:1:1", "s:1:2")
        fun count(mode: String, seen: Set<String>, last: String = "2026-09-01T00:00:00.000Z", type: String = "series", noNotif: Boolean = false) =
            Library.newEpisodeCount(type, noNotif, seen, videos, mode, last, isAired)

        assertEquals(0, count("aired", emptySet()))
        assertEquals(0, count("aired", seen, noNotif = true))
        assertEquals(0, count("aired", setOf("s:1:1"), type = "movie"))
        assertEquals(0, count("off", seen))
        // Newly aired: only episodes out after the last watch.
        assertEquals(2, count("aired", seen))
        assertEquals(1, count("aired", seen, last = "2026-10-05T00:00:00.000Z"))
        assertEquals(0, count("aired", setOf("s:1:1"), last = "2026-10-09T00:00:00.000Z"))
        // Current season: the rest of the season of the next episode, never later seasons.
        assertEquals(1, count("season", setOf("s:1:1")))
        assertEquals(2, count("season", seen))
        assertEquals(0, count("season", setOf("s:2:2")))

        val long = (1..12).flatMap { s -> (1..24).map { e -> Video("s:$s:$e", "E", s, e, null, null, "2010-01-01") } }
        assertEquals(23, Library.newEpisodeCount("series", false, setOf("s:1:1"), long, "season", "2026-01-01T00:00:00Z", isAired))
        assertEquals(0, Library.newEpisodeCount("series", false, setOf("s:1:1"), long, "aired", "2026-01-01T00:00:00Z", isAired))
    }

    @Test
    fun deduplicatesAliasesAndHidesAllDuplicatesTogether() {
        val tmdbOdyssey = entry("tmdb:1368337", "movie", 1_200_000, 7_200_000).apply {
            put("name", "The Odyssey")
            put("removed", false)
            put("temp", false)
            state.put("lastWatched", "2026-12-26T02:00:00.000Z")
        }
        val imdbOdyssey = entry("tt33764258", "movie", 600_000, 7_200_000).apply {
            put("name", "The Odyssey")
            state.put("lastWatched", "2026-12-26T01:00:00.000Z")
            state.put("watched", "bitfield")
        }
        val dune1984 = entry("tt0087182", "movie", 300_000, 8_000_000).apply {
            put("name", "Dune")
            put("year", "1984")
        }
        val dune2021 = entry("tt1160419", "movie", 400_000, 9_000_000).apply {
            put("name", "Dune")
            put("year", "2021")
        }
        val squidGame = entry("tmdb:93405", "series", 200_000, 3_600_000).apply {
            put("name", "오징어 게임")
        }
        val parasite = entry("tt10919420", "series", 250_000, 3_600_000).apply {
            put("name", "기생충")
        }

        val all = listOf(tmdbOdyssey, imdbOdyssey, dune1984, dune2021, squidGame, parasite)
        val cw = Library.continueWatching(all)
        assertEquals(5, cw.size)
        assertEquals("tmdb:1368337", cw.first().optString("_id"))

        val stale = Library.staleDuplicatesToClear(all, tmdbOdyssey)
        assertEquals(listOf("tt33764258"), stale.map { it.optString("_id") })
        assertEquals(0L, stale.first().state.optLong("timeOffset"))

        val hidden = Library.hideMatchingFromContinueWatching(all, tmdbOdyssey)
        assertEquals(setOf("tmdb:1368337", "tt33764258"), hidden.map { it.first.optString("_id") }.toSet())
        val updatedById = hidden.associate { it.first.optString("_id") to it.first }
        assertEquals(false, updatedById["tmdb:1368337"]?.optBoolean("removed"))
        assertEquals("bitfield", updatedById["tt33764258"]?.state?.optString("watched"))
        val after = Library.continueWatching(all.map { updatedById[it.optString("_id")] ?: it })
        assertEquals(4, after.size)
    }

    @Test
    fun resolvesRpdbPosterRatingsWithFallbackAndStripWhenDisabled() {
        val (imdbPrimary, imdbFallback) = resolveRpdbPosterUrls(
            "tt1160419", "movie", "https://images.metahub.space/poster/medium/tt1160419/img", showRatings = true
        )
        assertEquals("https://api.ratingposterdb.com/$DEFAULT_RPDB_POSTER_KEY/imdb/poster-default/tt1160419.jpg", imdbPrimary)
        assertEquals("https://images.metahub.space/poster/medium/tt1160419/img", imdbFallback)

        val (tmdbPrimary, tmdbFallback) = resolveRpdbPosterUrls(
            "tmdb:63247", "series", "https://image.tmdb.org/t/p/w500/abc.jpg", showRatings = true, apiKey = "custom"
        )
        assertEquals("https://api.ratingposterdb.com/custom/tmdb/poster-default/series-63247.jpg", tmdbPrimary)
        assertEquals("https://image.tmdb.org/t/p/w500/abc.jpg", tmdbFallback)

        val (cleanPrimary, _) = resolveRpdbPosterUrls(
            "tt33764258", "movie", "https://api.ratingposterdb.com/t0-free-rpdb/imdb/poster-default/tt33764258.jpg", showRatings = false
        )
        assertEquals("https://images.metahub.space/poster/medium/tt33764258/img", cleanPrimary)
    }

    private fun entry(id: String, type: String, offset: Long, duration: Long) =
        Library.newItem(id, type, id, null).apply {
            state.put("lastWatched", "2026-11-12T12:00:00.000Z")
                .put("timeOffset", offset).put("duration", duration)
            if (type == "series") state.put("video_id", "$id:1:2")
        }
}
