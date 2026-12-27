package dev.alder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartSubtitlePickerTest {
    @Test
    fun groupsLanguagesAndRanksBestReleaseMatch() {
        val subs = listOf(
            Subtitle("https://s/en1", "eng", "OS", "Show.S01E01.720p.HDTV-LOL.srt"),
            Subtitle("https://s/en2", "en", "OS", "Show.S01E01.1080p.WEB-DL-NTb.srt", matchType = "h"),
            Subtitle("https://s/ko1", "kor", "OS", "Show.S01E01.1080p.WEB-DL-NTb.srt"),
            Subtitle("https://s/ko2", "ko", "SubDL", "Show.S01E02.1080p.srt"),
        )
        val groups = SmartSubtitlePicker.groupByLanguage(subs, "ko")
        assertEquals(listOf("ko", "en"), groups.map { it.code })
        assertEquals(2, groups[0].count)

        val rankedKo = SmartSubtitlePicker.rankCandidates(
            groups[0].candidates,
            "Show.S01E01.1080p.AMZN.WEB-DL.DDP5.1.H.264-NTb.mkv",
            "tt1234567:1:1",
        )
        assertEquals("https://s/ko1", rankedKo.first().url)
    }

    @Test
    fun rejectsHtmlAndRescalesPalToNtsc() {
        assertTrue(SmartSubtitlePicker.verifyAndPrepare("<!DOCTYPE html><html>err</html>".toByteArray()).isFailure)

        val srt = """
            1
            00:01:00,000 --> 00:01:02,000
            Line 1

            2
            00:02:00,000 --> 00:02:02,000
            Line 2

            3
            00:03:00,000 --> 00:03:02,000
            Line 3

            4
            00:04:00,000 --> 00:04:02,000
            Line 4

            5
            00:10:00,000 --> 00:10:02,000
            Line 5
        """.trimIndent()
        val res = SmartSubtitlePicker.verifyAndPrepare(
            srt.toByteArray(),
            videoDurationMs = 628_000L,
            videoFps = 23.976,
            subFpsMilli = 25000,
        ).getOrThrow()
        assertEquals(5, res.cueCount)
        assertEquals("Auto-synced 25→23.976fps", res.resyncNote)
        assertTrue(res.content.contains("00:10:25,6"))
    }

    @Test
    fun computesOpenSubtitlesHashAndCrossCorrelatesDrift() {
        val head = ByteArray(65_536) { 0x01 }
        val tail = ByteArray(65_536) { 0x02 }
        val h = SmartSubtitlePicker.computeHashFromChunks(1_048_576L, head, tail)
        assertEquals(16, h.length)

        val refSrt = (1..20).joinToString("\n\n") { i ->
            val s = i * 25_000L
            val e = s + 2_000L
            "$i\n00:${"%02d".format(s / 60_000)}:${"%02d".format((s % 60_000) / 1000)},${"%03d".format(s % 1000)} --> 00:${"%02d".format(e / 60_000)}:${"%02d".format((e % 60_000) / 1000)},${"%03d".format(e % 1000)}\nRef $i"
        }
        val targetSrt = (1..20).joinToString("\n\n") { i ->
            val refS = i * 25_000L
            val s = ((refS - 3_500L) * (23.976 / 25.0)).toLong()
            val e = s + 2_000L
            "$i\n00:${"%02d".format(s / 60_000)}:${"%02d".format((s % 60_000) / 1000)},${"%03d".format(s % 1000)} --> 00:${"%02d".format(e / 60_000)}:${"%02d".format((e % 60_000) / 1000)},${"%03d".format(e % 1000)}\nTarget $i"
        }
        val synced = SmartSubtitlePicker.autoSyncAgainstReference(targetSrt, refSrt)
        assertTrue(synced != null)
        assertTrue(kotlin.math.abs(synced!!.first - (25.0 / 23.976)) < 0.002)
        assertTrue(kotlin.math.abs(synced.second - 3_500L) <= 200L)
    }

    @Test
    fun groupsMultiLanguagePreferredCsvInPriorityOrder() {
        val subs = listOf(
            Subtitle("https://s/es", "spl", "OS"),
            Subtitle("https://s/fr", "fra", "OS"),
            Subtitle("https://s/ko", "kor", "OS"),
            Subtitle("https://s/en", "eng", "OS"),
            Subtitle("https://s/zh", "zht", "OS"),
        )
        val groups = SmartSubtitlePicker.groupByLanguage(subs, "en,ko,fr")
        assertEquals(listOf("en", "ko", "fr", "zh", "es"), groups.map { it.code })
        assertEquals("French", groups[2].name)
    }

    @Test
    fun filtersGroupsToPreferredWithActiveAndEmptyFallback() {
        val subs = listOf(
            Subtitle("https://s/en", "eng", "OS"),
            Subtitle("https://s/ko", "kor", "OS"),
            Subtitle("https://s/fr", "fra", "OS"),
            Subtitle("https://s/sq", "alb", "OS"),
            Subtitle("https://s/ar", "ara", "OS"),
        )
        val groups = SmartSubtitlePicker.groupByLanguage(subs, "en,ko,fr")
        assertEquals(
            listOf("en", "ko", "fr"),
            SmartSubtitlePicker.filterGroupsToPreferred(groups, "en,ko,fr").map { it.code },
        )
        assertEquals(
            listOf("en", "ko", "fr", "ar"),
            SmartSubtitlePicker.filterGroupsToPreferred(groups, "en,ko,fr", "ar").map { it.code },
        )
        assertEquals(
            groups.map { it.code },
            SmartSubtitlePicker.filterGroupsToPreferred(groups, "ja").map { it.code },
        )
    }

    @Test
    fun picksAutoSubtitleGroupByPriorityEmbeddedRankAndRememberedOverride() {
        val subs = listOf(
            Subtitle("https://s/en", "eng", "OS"),
            Subtitle("https://s/ko", "kor", "OS"),
            Subtitle("https://s/fr", "fra", "OS"),
        )
        val groups = SmartSubtitlePicker.groupByLanguage(subs, "ko,en,fr")
        assertEquals("ko", SmartSubtitlePicker.pickAutoSubtitleGroup(groups, "ko,en,fr", null, null)?.code)
        assertEquals("ko", SmartSubtitlePicker.pickAutoSubtitleGroup(groups, "ko,en,fr", null, "eng")?.code)
        assertEquals(null, SmartSubtitlePicker.pickAutoSubtitleGroup(groups, "ko,en,fr", null, "kor"))
        assertEquals("fr", SmartSubtitlePicker.pickAutoSubtitleGroup(groups, "ko,en,fr", "fr", "kor")?.code)
        assertEquals(null, SmartSubtitlePicker.pickAutoSubtitleGroup(groups, "ko,en,fr", "off", null))
    }

    @Test
    fun picksCleanOriginalLanguageConsensusRefsForNoHashSlowHorsesCase() {
        val subs = listOf(
            Subtitle("https://s/ko1", "kor", "OS", "Slow.Horses.S04E01"),
            Subtitle("https://s/en-cam", "eng", "OS", "Slow.Horses.S04E01.CAM"),
            Subtitle("https://s/en1", "eng", "OS", "Slow.Horses.S04E01.ATVP.WEB-DL"),
            Subtitle("https://s/en2", "eng", "OS", "Slow.Horses.S04E01.WEB-DL"),
        )
        val cands = SmartSubtitlePicker.pickConsensusReferenceCandidates(
            subs,
            "https://s/ko1",
            "en",
            "Slow.Horses.S04E01.2160p.ATVP.WEB-DL.DDP5.1-FLUX",
            "tt5875444:4:1",
        )
        assertEquals(listOf("https://s/en1", "https://s/en2"), cands.map { it.url })
        assertTrue(
            SmartSubtitlePicker.pickConsensusReferenceCandidates(
                subs,
                "https://s/en1",
                "en",
                "Slow.Horses.S04E01",
                "tt5875444:4:1",
            ).isEmpty()
        )
    }
}
