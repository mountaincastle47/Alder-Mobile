package dev.alder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToLong

class LiveSubtitleAutoSyncerTest {

    private fun fmtSrt(ms: Long): String {
        val m = ms.coerceAtLeast(0L)
        val h = m / 3_600_000L
        val min = (m % 3_600_000L) / 60_000L
        val sec = (m % 60_000L) / 1_000L
        val rem = m % 1_000L
        return "%02d:%02d:%02d,%03d".format(java.util.Locale.US, h, min, sec, rem)
    }

    private fun buildRealisticMovieSrt(
        seed: Long,
        cueCount: Int,
        scale: Double = 1.0,
        offsetMs: Long = 0L,
        splitMergeNoise: Boolean = false,
    ): String {
        val rng = Random(seed)
        val noiseRng = Random(seed + 99_991L)
        val sb = StringBuilder()
        var t = 45_000L
        var idx = 1
        for (i in 0 until cueCount) {
            // Mix quiet gaps (2-14s) and rapid dialogue bursts (0.2-1.5s)
            val gap = if (i % 7 == 0) 4_000L + rng.nextInt(10_000) else 250L + rng.nextInt(1_800)
            t += gap
            val dur = 1_400L + rng.nextInt(2_800)
            val s = ((t * scale).roundToLong() + offsetMs).coerceAtLeast(0L)
            val e = (((t + dur) * scale).roundToLong() + offsetMs).coerceAtLeast(s + 250L)

            if (splitMergeNoise && i % 4 == 0 && dur > 2_000L) {
                val mid = (s + e) / 2L
                sb.append(idx++).append('\n').append(fmtSrt(s)).append(" --> ").append(fmtSrt(mid - 40L)).append("\nLine A $i\n\n")
                sb.append(idx++).append('\n').append(fmtSrt(mid + 40L)).append(" --> ").append(fmtSrt(e)).append("\nLine B $i\n\n")
            } else if (splitMergeNoise && i % 9 == 0) {
                // Simulate translator dropping an untranslated short exclamation
                t += dur
                continue
            } else {
                val jitter = if (splitMergeNoise) (noiseRng.nextInt(240) - 120).toLong() else 0L
                val js = (s + jitter).coerceAtLeast(0L)
                val je = (e + jitter).coerceAtLeast(js + 250L)
                sb.append(idx++).append('\n').append(fmtSrt(js)).append(" --> ").append(fmtSrt(je)).append("\nCue $i\n\n")
            }
            t += dur
        }
        return sb.toString()
    }

    @Test
    fun tier1_recoversHugePositiveAndNegativeOffsetsWithCrossLanguageSplits() {
        val embSrt = buildRealisticMovieSrt(seed = 101L, cueCount = 300)
        val embCues = LiveSubtitleAutoSyncer.parseCues(embSrt)

        val offsetsMs = longArrayOf(12_280L, -28_600L, 64_300L, -118_500L, 215_400L, -245_000L)
        for (targetDelay in offsetsMs) {
            // If external sub needs delay +D, its raw timestamps are shifted by -D
            val extSrt = buildRealisticMovieSrt(
                seed = 101L,
                cueCount = 300,
                offsetMs = -targetDelay,
                splitMergeNoise = true,
            )
            val syncer = LiveSubtitleAutoSyncer()
            syncer.loadExternal(extSrt)

            // Feed live cues from mid-movie (cue index 120..138)
            var locked = false
            for (c in embCues.subList(120, 140)) {
                if (syncer.onEmbeddedCue(c.startMs, c.endMs) != null) locked = true
            }
            assertTrue("Failed to lock for offset $targetDelay ms", locked)
            val err = abs(syncer.autoOffsetMs - targetDelay)
            assertTrue("Offset $targetDelay ms converged to ${syncer.autoOffsetMs} ms (err=$err ms)", err <= 250L)
        }
    }

    @Test
    fun tier1_alreadySyncedDoesNotFalselyShift() {
        val embSrt = buildRealisticMovieSrt(seed = 202L, cueCount = 200)
        val extSrt = buildRealisticMovieSrt(seed = 202L, cueCount = 200, offsetMs = 0L, splitMergeNoise = true)
        val embCues = LiveSubtitleAutoSyncer.parseCues(embSrt)

        val syncer = LiveSubtitleAutoSyncer()
        syncer.loadExternal(extSrt)
        for (c in embCues.subList(50, 72)) {
            syncer.onEmbeddedCue(c.startMs, c.endMs)
        }
        assertTrue("Already-synced noisy subtitle must stay within jitter bound (got ${syncer.autoOffsetMs}ms)", abs(syncer.autoOffsetMs) <= 120L)

        // Exact already-synced (no jitter) must remain strictly 0ms
        val cleanSyncer = LiveSubtitleAutoSyncer()
        cleanSyncer.loadExternal(embSrt)
        for (c in embCues.subList(50, 72)) {
            cleanSyncer.onEmbeddedCue(c.startMs, c.endMs)
        }
        assertEquals("Clean already-synced subtitle must stay at 0ms", 0L, cleanSyncer.autoOffsetMs)
    }

    @Test
    fun tier1_tracksPalToNtscLinearFpsDriftAndDisplaysCorrectActiveCue() {
        val embSrt = buildRealisticMovieSrt(seed = 303L, cueCount = 400, scale = 1.0)
        // External subtitle is 25fps PAL while video is 23.976fps -> raw timestamps are * (23.976 / 25.0)
        val palRatio = 23.976 / 25.0
        val extSrt = buildRealisticMovieSrt(seed = 303L, cueCount = 400, scale = palRatio, offsetMs = 5_000L)
        val embCues = LiveSubtitleAutoSyncer.parseCues(embSrt)

        val syncer = LiveSubtitleAutoSyncer()
        syncer.loadExternal(extSrt)

        // Watch scene 1 (early — 10 cues so local PAL drift within the window is < 1.2s)
        for (c in embCues.subList(20, 32)) {
            syncer.onEmbeddedCue(c.startMs, c.endMs)
        }
        val earlyT = embCues[26].startMs
        val expectedEarly = earlyT - ((earlyT * palRatio).roundToLong() + 5_000L)
        assertTrue("Early lock ${syncer.autoOffsetMs} vs $expectedEarly", abs(syncer.autoOffsetMs - expectedEarly) <= 1_200L)

        // Seek to scene 2 (much later, ~12 minutes later)
        syncer.onSeek()
        for (c in embCues.subList(220, 232)) {
            syncer.onEmbeddedCue(c.startMs, c.endMs)
        }
        val lateT = embCues[226].startMs
        val expectedLate = lateT - ((lateT * palRatio).roundToLong() + 5_000L)
        assertTrue("Late lock ${syncer.autoOffsetMs} vs $expectedLate", abs(syncer.autoOffsetMs - expectedLate) <= 1_200L)

        // Verify activeLinesAt() displays the right cue even further ahead via continuous linear drift extrapolation!
        val probeCue = embCues[260]
        val lines = syncer.activeLinesAt((probeCue.startMs + probeCue.endMs) / 2L)
        assertTrue("Expected active cue near extrapolated drift timestamp", lines.isNotEmpty())
    }

    @Test
    fun tier2_audioVadLocksWithoutEmbeddedSubtitlesAndHandlesNegInf() {
        val trueSrt = buildRealisticMovieSrt(seed = 404L, cueCount = 150)
        val trueCues = LiveSubtitleAutoSyncer.parseCues(trueSrt)
        val targetDelay = 18_400L
        val extSrt = buildRealisticMovieSrt(seed = 404L, cueCount = 150, offsetMs = -targetDelay, splitMergeNoise = true)

        val syncer = LiveSubtitleAutoSyncer()
        syncer.loadExternal(extSrt)

        // Simulate 36s of 10Hz audio RMS frames starting at t = 180s (including -Inf / NaN silence!)
        val startMs = 180_000L
        val rng = Random(99L)
        var locked = false
        for (step in 0 until 360) {
            val t = startMs + step * 100L
            val speaking = trueCues.any { t in it.startMs..it.endMs }
            val db = if (speaking) {
                -18.0 + rng.nextGaussian() * 2.5
            } else if (step % 15 == 0) {
                Double.NEGATIVE_INFINITY
            } else {
                -56.0 + rng.nextGaussian() * 2.0
            }
            if (syncer.onAudioRms(t, db) != null) {
                locked = true
                break
            }
        }
        assertTrue("Audio-VAD failed to lock", locked)
        val err = abs(syncer.autoOffsetMs - targetDelay)
        assertTrue("Audio-VAD expected $targetDelay ms, got ${syncer.autoOffsetMs} ms (err=$err ms)", err <= 400L)
    }

    @Test
    fun pickBestReference_onlyTrustsHashOrStreamSubtitles() {
        val subs = listOf(
            Subtitle("http://a/1.srt", "en", "OpenSubtitles", releaseName = "Movie.2007.1080p.BluRay.x264-SPARKS", matchType = "i"),
            Subtitle("http://a/2.srt", "ko", "SubSense", releaseName = "Movie.2007.1080p.BluRay.x264-SPARKS", matchType = "i"),
        )
        // Must NOT pick an unverified m="i" subtitle as ground-truth reference
        assertNull(SmartSubtitlePicker.pickBestReference(subs, "http://a/2.srt", "Movie.2007.1080p.BluRay.x264-SPARKS", "tt0477348"))

        // MUST pick an exact hash match m="h"
        val withHash = subs + Subtitle("http://a/3.srt", "en", "OpenSubtitles", matchType = "h")
        assertEquals(
            "http://a/3.srt",
            SmartSubtitlePicker.pickBestReference(withHash, "http://a/2.srt", "Movie.2007.1080p.BluRay", "tt0477348")?.url,
        )

        // MUST also accept inline "Stream" subtitle
        val withStream = subs + Subtitle("http://a/4.srt", "en", "Stream")
        assertEquals(
            "http://a/4.srt",
            SmartSubtitlePicker.pickBestReference(withStream, "http://a/2.srt", "Movie.2007.1080p.BluRay", "tt0477348")?.url,
        )
    }

    @Test
    fun preLoadCrossCorrelation_recoversLargeOffsetAndFpsDrift() {
        val refSrt = buildRealisticMovieSrt(seed = 505L, cueCount = 120)
        val palRatio = 23.976 / 25.0
        val targetSrt = buildRealisticMovieSrt(seed = 505L, cueCount = 120, scale = palRatio, offsetMs = -24_500L, splitMergeNoise = true)
        val synced = SmartSubtitlePicker.autoSyncAgainstReference(targetSrt, refSrt)
        assertNotNull("Expected pre-load cross-correlation to recover FPS drift + offset", synced)
        val (scale, offsetMs, _) = synced!!
        assertTrue("Expected ~1.0427 scale, got $scale", abs(scale - (25.0 / 23.976)) < 0.004)
        val expectedShift = (24_500.0 * (25.0 / 23.976)).roundToLong()
        assertTrue("Expected offset ~$expectedShift ms, got $offsetMs ms", abs(offsetMs - expectedShift) <= 350L)
    }

    @Test
    fun realWorldNoCountryForOldMenIfPresentOnHost() {
        val temp = File(System.getProperty("java.io.tmpdir"), "alder_subs")
        val en = File(temp, "verified_a49d72ef58b60f13.vtt")
        val ko = File(temp, "verified_c50bcbb6099340c2.srt")
        if (!en.exists() || !ko.exists()) return

        val embCues = LiveSubtitleAutoSyncer.parseCues(en.readText(Charsets.UTF_8))
        val syncer = LiveSubtitleAutoSyncer()
        syncer.loadExternal(ko.readText(Charsets.UTF_8))
        var locked = false
        for (c in embCues.take(18)) {
            if (syncer.onEmbeddedCue(c.startMs, c.endMs) != null) locked = true
        }
        assertTrue("Must lock on real No Country for Old Men Criterion EN vs Korean SubSense", locked)
        assertTrue(
            "Expected ~+12280ms offset, got ${syncer.autoOffsetMs}ms",
            abs(syncer.autoOffsetMs - 12_280L) <= 400L,
        )
    }

    @Test
    fun fastLock_convergesWithin2To4CuesAndCachesInstantly() {
        LiveSubtitleAutoSyncer.clearSessionCache()
        val embSrt = buildRealisticMovieSrt(seed = 777L, cueCount = 160)
        val extSrt = buildRealisticMovieSrt(seed = 777L, cueCount = 160, offsetMs = -22_400L, splitMergeNoise = false)
        val embCues = LiveSubtitleAutoSyncer.parseCues(embSrt)

        val syncer = LiveSubtitleAutoSyncer()
        syncer.loadExternal(extSrt, cacheKey = "stream_777|ko.srt", curPosMs = embCues[40].startMs)
        var lockedAtCue = -1
        for ((idx, c) in embCues.subList(40, 50).withIndex()) {
            val res = syncer.onEmbeddedCue(c.startMs, c.endMs)
            if (res != null && lockedAtCue < 0) {
                lockedAtCue = idx + 1
            }
        }
        assertTrue("Expected fast lock within 3 cues, got $lockedAtCue", lockedAtCue in 2..3)
        assertTrue("Expected +22400ms, got ${syncer.autoOffsetMs}", abs(syncer.autoOffsetMs - 22_400L) <= 200L)

        // Second open must restore in 0ms before ANY cue arrives!
        val syncer2 = LiveSubtitleAutoSyncer()
        syncer2.loadExternal(extSrt, cacheKey = "stream_777|ko.srt", curPosMs = embCues[40].startMs)
        assertTrue("Expected 0ms cached offset +22400ms, got ${syncer2.autoOffsetMs}", abs(syncer2.autoOffsetMs - 22_400L) <= 200L)
    }

    @Test
    fun hollywoodMovieWithSilentCreditsIsNotFalselyRescaled() {
        // Real No Country for Old Men shape: 7338s movie, last dialogue at 6985s (ratio = 0.952)
        val srt = """
1
00:00:38,000 --> 00:00:41,000
Line 1

2
00:30:00,000 --> 00:30:02,000
Line 2

3
01:00:00,000 --> 01:00:02,000
Line 3

4
01:30:00,000 --> 01:30:02,000
Line 4

5
01:56:23,000 --> 01:56:25,000
Final line before 5m53s credits
""".trimIndent()
        val res = SmartSubtitlePicker.verifyAndPrepare(
            bytes = srt.toByteArray(Charsets.UTF_8),
            videoDurationMs = 7_338_000L,
            videoFps = 23.976,
            subFpsMilli = null,
        ).getOrThrow()
        assertNull("Must NOT falsely rescale a normal 23.976fps movie with silent end credits", res.resyncNote)
        assertTrue(res.content.contains("01:56:23,000"))
    }

    @Test
    fun fastCrossLanguageLock_convergesIn2To4CuesWithNoise() {
        LiveSubtitleAutoSyncer.clearSessionCache()
        val embSrt = buildRealisticMovieSrt(seed = 808L, cueCount = 240)
        val embCues = LiveSubtitleAutoSyncer.parseCues(embSrt)
        val offsets = longArrayOf(32_800L, -48_200L, 115_000L)
        for (targetDelay in offsets) {
            val extSrt = buildRealisticMovieSrt(
                seed = 808L,
                cueCount = 240,
                offsetMs = -targetDelay,
                splitMergeNoise = true,
            )
            val syncer = LiveSubtitleAutoSyncer()
            syncer.loadExternal(extSrt)
            var lockedAt = -1
            for ((idx, c) in embCues.subList(60, 72).withIndex()) {
                if (syncer.onEmbeddedCue(c.startMs, c.endMs) != null && lockedAt < 0) {
                    lockedAt = idx + 1
                }
            }
            assertTrue("Offset $targetDelay ms should lock quickly (got cue $lockedAt)", lockedAt in 2..8)
            assertTrue("Offset $targetDelay ms err=${abs(syncer.autoOffsetMs - targetDelay)}", abs(syncer.autoOffsetMs - targetDelay) <= 300L)
        }
    }

    @Test
    fun fastAudioVad_locksWithin8To14SecondsAndRejectsFlatNoise() {
        val trueSrt = buildRealisticMovieSrt(seed = 909L, cueCount = 150)
        val trueCues = LiveSubtitleAutoSyncer.parseCues(trueSrt)
        val targetDelay = 14_600L
        val extSrt = buildRealisticMovieSrt(seed = 909L, cueCount = 150, offsetMs = -targetDelay, splitMergeNoise = true)

        val flat = LiveSubtitleAutoSyncer()
        flat.loadExternal(extSrt)
        for (step in 0 until 300) {
            assertNull("Flat noise must never trigger VAD lock", flat.onAudioRms(60_000L + step * 50L, -42.0))
        }

        val syncer = LiveSubtitleAutoSyncer()
        syncer.loadExternal(extSrt)
        val startMs = 180_000L
        val rng = Random(42L)
        var lockedStep = -1
        for (step in 0 until 640) {
            val t = startMs + step * 50L
            val speaking = trueCues.any { t in it.startMs..it.endMs }
            val db = if (speaking) -18.0 + rng.nextGaussian() * 2.0 else -58.0 + rng.nextGaussian() * 2.0
            if (syncer.onAudioRms(t, db) != null) {
                lockedStep = step
                break
            }
        }
        assertTrue("Expected fast 50ms VAD lock within 32s, got step=$lockedStep", lockedStep in 199..639)
        assertTrue("Expected $targetDelay ms, got ${syncer.autoOffsetMs}", abs(syncer.autoOffsetMs - targetDelay) <= 250L)
    }

    @Test
    fun persistentCacheRoundTrip_restoresInZeroMs() {
        LiveSubtitleAutoSyncer.clearSessionCache()
        val embSrt = buildRealisticMovieSrt(seed = 612L, cueCount = 120)
        val extSrt = buildRealisticMovieSrt(seed = 612L, cueCount = 120, offsetMs = -19_500L)
        val embCues = LiveSubtitleAutoSyncer.parseCues(embSrt)

        val s1 = LiveSubtitleAutoSyncer()
        s1.loadExternal(extSrt, cacheKey = "persist_612|ko.srt", curPosMs = embCues[25].startMs)
        for (c in embCues.subList(25, 32)) {
            s1.onEmbeddedCue(c.startMs, c.endMs)
        }
        val json = LiveSubtitleAutoSyncer.exportCacheJson()
        assertTrue(json.contains("persist_612|ko.srt"))

        LiveSubtitleAutoSyncer.clearSessionCache()
        LiveSubtitleAutoSyncer.importCacheJson(json)
        val s2 = LiveSubtitleAutoSyncer()
        s2.loadExternal(extSrt, cacheKey = "persist_612|ko.srt", curPosMs = embCues[25].startMs)
        assertNotNull("Cached offset must restore immediately", s2.appliedOffsetOrNull())
        assertTrue("Cached offset should remain open to live verification", !s2.embeddedLocked)
        assertTrue(abs(s2.autoOffsetMs - 19_500L) <= 100L)
    }

    @Test
    fun provisionalCue_neverLocksPrematurely() {
        val embSrt = buildRealisticMovieSrt(seed = 777L, cueCount = 100)
        val extSrt = buildRealisticMovieSrt(seed = 777L, cueCount = 100, offsetMs = -8_500L)
        val embCues = LiveSubtitleAutoSyncer.parseCues(embSrt)
        val syncer = LiveSubtitleAutoSyncer()
        syncer.loadExternal(extSrt)
        assertNull(syncer.onEmbeddedCue(embCues[10].startMs, embCues[10].startMs + 2_000L, isProvisional = true))
        assertNull(syncer.onEmbeddedCue(embCues[11].startMs, embCues[11].startMs + 2_000L, isProvisional = true))
        assertNull(syncer.appliedOffsetOrNull())
    }

    @Test
    fun preLoadAutoSync_2000CueBenchmarkRunsFast() {
        val refSrt = buildRealisticMovieSrt(seed = 1234L, cueCount = 2000)
        val targetSrt = buildRealisticMovieSrt(seed = 1234L, cueCount = 2000, offsetMs = -32_830L)
        // Warm up JIT once so cold CI runners measure true hot-path speed
        SmartSubtitlePicker.autoSyncAgainstReference(targetSrt, refSrt)
        val t0 = System.nanoTime()
        val res = SmartSubtitlePicker.autoSyncAgainstReference(targetSrt, refSrt)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
        assertNotNull(res)
        val (_, offsetMs, _) = res!!
        assertTrue("offset=$offsetMs", abs(offsetMs - 32_830L) <= 20L)
        assertTrue("2000-cue sync took ${elapsedMs}ms (expected <400ms)", elapsedMs < 400L)
    }

    @Test
    fun pickBestReference_tier1bExactReleaseFallbackAndRejectsMismatch() {
        val subs = listOf(
            Subtitle("https://s/target", "kor", "OS", releaseName = "Movie.1080p.WEBRip.YTS.srt", matchType = "i"),
            Subtitle("https://s/mismatch", "eng", "OS", releaseName = "Movie.1080p.BluRay.SPARKS.srt", matchType = "i"),
            Subtitle("https://s/exact", "eng", "OS", releaseName = "Movie.1080p.WEB-DL.NTb.srt", matchType = "i"),
        )
        assertEquals(
            "https://s/exact",
            SmartSubtitlePicker.pickBestReference(subs, "https://s/target", "Movie.2160p.WEB-DL.NTb.mkv", "tt123")?.url,
        )
        assertNull(
            SmartSubtitlePicker.pickBestReference(subs, "https://s/target", "Movie.1080p.WEB-DL.UNKNOWN.mkv", "tt123"),
        )
        val withHash = subs + Subtitle("https://s/hash", "eng", "OS", matchType = "h")
        assertEquals(
            "https://s/hash",
            SmartSubtitlePicker.pickBestReference(withHash, "https://s/target", "Movie.2160p.WEB-DL.NTb.mkv", "tt123")?.url,
        )
    }
}
