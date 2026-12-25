package dev.alder

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SubtitleFilesTest {
    private val srt = "1\n00:00:01,000 --> 00:00:02,000\nZażółć gęślą jaźń\n"

    @Test fun aZipGivesTheSubtitleInside() {
        val zip = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                z.putNextEntry(ZipEntry("readme.txt")); z.write("from SubDL".toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("Film.2020.pl.srt")); z.write(srt.toByteArray()); z.closeEntry()
            }
        }.toByteArray()
        assertEquals(srt, String(SubtitleFiles.unpack(zip)))
    }

    @Test fun oldCodePagesBecomeUtf8() {
        assertEquals(srt, SubtitleFiles.decode(srt.toByteArray(charset("windows-1250")), "pol"))
        val arabic = "مرحبا"
        assertEquals(arabic, SubtitleFiles.decode(arabic.toByteArray(charset("windows-1256")), "ara"))
    }

    @Test fun utf8StaysAndLosesItsMark() {
        assertEquals(srt, SubtitleFiles.decode(("﻿" + srt).toByteArray(), "pol"))
        assertEquals(srt, SubtitleFiles.decode(srt.toByteArray(), "eng"))
    }

    @Test fun theFormatComesFromTheText() {
        assertEquals(MimeTypes.APPLICATION_SUBRIP, SubtitleFiles.mimeOf(srt))
        assertEquals(MimeTypes.TEXT_VTT, SubtitleFiles.mimeOf("WEBVTT\n\n00:01.000 --> 00:02.000\nHi"))
        assertEquals(MimeTypes.TEXT_SSA, SubtitleFiles.mimeOf("[Script Info]\nTitle: x\n[Events]\n"))
    }

    @Test fun sanitizesGluedAndMalformedTimestamps() {
        val glued = "476\n00:38:05,766 --> 00:38:08,401\n묻지도 마십쇼00:39:09,664 --> 00:39:13,133기다려봐\n"
        val fixed = SubtitleFiles.sanitizeSrtVtt(glued)
        assert(fixed.contains("묻지도 마십쇼\n\n00:39:09,664 --> 00:39:13,133\n기다려봐"))

        val badArrow = "1\n42:00.1 >>> 42:02.1\nHello world\n"
        val fixedArrow = SubtitleFiles.sanitizeSrtVtt(badArrow)
        assert(fixedArrow.contains("00:42:00,100 --> 00:42:02,100\nHello world"))
        assert(!fixedArrow.contains(">>>"))
    }
}
