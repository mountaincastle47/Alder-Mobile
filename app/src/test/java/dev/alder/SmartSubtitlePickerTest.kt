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
}
