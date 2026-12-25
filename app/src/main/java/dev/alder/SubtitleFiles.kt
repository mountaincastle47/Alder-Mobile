package dev.alder

import androidx.media3.common.MimeTypes
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * An add-on's subtitle file made ready for ExoPlayer, as Stremio's streaming server does it for its own player: SubDL
 * sends .zip archives and many files are in the old Windows code page of their language, and ExoPlayer reads neither
 * (a zip showed nothing, Arabic or Polish showed as broken letters). The file is unpacked, turned into UTF-8 and kept
 * in [dir]; its format comes from the text, not the link (OpenSubtitles' links have no file extension).
 */
internal object SubtitleFiles {
    class Ready(val file: File, val mimeType: String)

    private const val MAX_SUBTITLE = 16 * 1024 * 1024 // a film's subtitle is under 1 MB; a packed file can't open to more

    /** Blocks on the network: off the main thread. */
    fun prepare(dir: File, sub: Subtitle): Ready {
        val name = "sub3-" + java.security.MessageDigest.getInstance("SHA-256").digest(sub.url.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(32)
        File(dir, "$name.txt").takeIf { it.exists() }?.let { it.setLastModified(System.currentTimeMillis()); return Ready(it, mimeOf(it.readText())) }
        val (rawUrl, sencHint) = SubtitleDecoder.rawSubtitleUrl(sub.url)
        val rawBytes = if (rawUrl != sub.url) {
            runCatching { Http.bytes(rawUrl, strict = true) }.getOrElse { Http.bytes(sub.url, strict = true) }
        } else {
            Http.bytes(sub.url, strict = true)
        }
        val decoded = decode(unpack(rawBytes), sub.lang, sencHint)
        val mime = mimeOf(decoded)
        val text = if (mime == MimeTypes.TEXT_SSA) decoded else sanitizeSrtVtt(decoded, mime == MimeTypes.TEXT_VTT)
        dir.mkdirs()
        // Files not used for a week go; a new one is written whole, then named, so a cut write is never served.
        val weekAgo = System.currentTimeMillis() - 7 * 24 * 3600_000L
        dir.listFiles()?.filter { (it.name.startsWith("sub-") || it.name.startsWith("sub2-") || it.name.startsWith("sub3-")) && it.lastModified() < weekAgo }?.forEach { it.delete() }
        val file = File(dir, "$name.txt")
        File.createTempFile(name, ".tmp", dir).apply { writeText(text); if (!renameTo(file)) { delete(); error("subtitle not saved") } }
        return Ready(file, mime)
    }

    private val inlineTimingRegex = Regex(
        """((?:\d{1,2}:)?\d{1,2}:\d{2}[,.]\d{1,3})\s*(?:--->|-->|>>>|->|=>)\s*((?:\d{1,2}:)?\d{1,2}:\d{2}[,.]\d{1,3})"""
    )

    private fun parseTsToMs(raw: String): Long? {
        val parts = raw.trim().replace(',', '.').split(':')
        return when (parts.size) {
            3 -> {
                val h = parts[0].toLongOrNull() ?: return null
                val m = parts[1].toLongOrNull() ?: return null
                val secParts = parts[2].split('.')
                val s = secParts[0].toLongOrNull() ?: return null
                val msStr = secParts.getOrNull(1) ?: "0"
                val ms = when (msStr.length) {
                    1 -> (msStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (msStr.toLongOrNull() ?: 0L) * 10L
                    else -> msStr.take(3).toLongOrNull() ?: 0L
                }
                h * 3_600_000L + m * 60_000L + s * 1_000L + ms
            }
            2 -> {
                val m = parts[0].toLongOrNull() ?: return null
                val secParts = parts[1].split('.')
                val s = secParts[0].toLongOrNull() ?: return null
                val msStr = secParts.getOrNull(1) ?: "0"
                val ms = when (msStr.length) {
                    1 -> (msStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (msStr.toLongOrNull() ?: 0L) * 10L
                    else -> msStr.take(3).toLongOrNull() ?: 0L
                }
                m * 60_000L + s * 1_000L + ms
            }
            else -> null
        }
    }

    private fun formatTs(ms: Long, isVtt: Boolean): String {
        val safe = ms.coerceAtLeast(0L)
        val h = safe / 3_600_000L
        val m = (safe % 3_600_000L) / 60_000L
        val s = (safe % 60_000L) / 1_000L
        val rem = safe % 1_000L
        val sep = if (isVtt) '.' else ','
        return String.format(java.util.Locale.US, "%02d:%02d:%02d%c%03d", h, m, s, sep, rem)
    }

    /**
     * Repairs malformed SRT/VTT subtitles: splits glued inline timestamps
     * (e.g. `묻지도 마십쇼00:39:09,664 --> 00:39:13,133기다려봐`), normalizes malformed arrows
     * (`>>>`, `--->`, `->`, `=>`) to ` --> `, and ensures blank lines separate adjacent cues.
     */
    internal fun sanitizeSrtVtt(text: String, isVtt: Boolean = false): String {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val out = ArrayList<String>()
        for (rawLine in normalized.lines()) {
            var rest = rawLine
            var guard = 0
            while (guard < 16) {
                val m = inlineTimingRegex.find(rest) ?: break
                guard++
                val prefix = rest.substring(0, m.range.first).trim()
                val sMs = parseTsToMs(m.groupValues[1]) ?: break
                val eMs = (parseTsToMs(m.groupValues[2]) ?: break).coerceAtLeast(sMs)
                val timingLine = "${formatTs(sMs, isVtt)} --> ${formatTs(eMs, isVtt)}"
                if (prefix.isNotEmpty()) {
                    out.add(prefix)
                    out.add("")
                } else if (out.isNotEmpty()) {
                    val prev = out.last().trim()
                    if (prev.isNotEmpty() && !prev.all { it.isDigit() }) {
                        out.add("")
                    }
                }
                val after = rest.substring(m.range.last + 1).trimStart()
                if (inlineTimingRegex.containsMatchIn(after)) {
                    out.add(timingLine)
                    rest = after
                    continue
                }
                if (prefix.isEmpty() && isVtt && after.isNotEmpty() && (':' in after || '%' in after) && after.all { it.code <= 127 }) {
                    out.add("$timingLine $after")
                } else {
                    out.add(timingLine)
                    if (after.isNotEmpty()) out.add(after)
                }
                rest = ""
                break
            }
            if (rest.isNotEmpty() || rawLine.isBlank()) {
                out.add(rest)
            }
        }
        return out.joinToString("\n") + "\n"
    }

    /** The subtitle inside a .zip or .gz, or the bytes as they are. */
    internal fun unpack(bytes: ByteArray): ByteArray = when {
        bytes.size > 3 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() ->
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                generateSequence { zip.nextEntry }.firstOrNull { e ->
                    !e.isDirectory && e.name.substringAfterLast('.').lowercase() in setOf("srt", "vtt", "ass", "ssa")
                }?.let { zip.readLimited(MAX_SUBTITLE) } ?: error("no subtitle in the archive")
            }
        bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte() ->
            GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readLimited(MAX_SUBTITLE) }
        else -> bytes
    }

    /** Full Unicode / legacy-charset decoding via SubtitleDecoder. */
    internal fun decode(bytes: ByteArray, lang: String, sencHint: String? = null): String =
        SubtitleDecoder.decode(bytes, lang, sencHint)

    internal fun mimeOf(text: String): String = text.trimStart().let {
        when {
            it.startsWith("WEBVTT") -> MimeTypes.TEXT_VTT
            it.startsWith("[Script Info]", ignoreCase = true) || "\n[Events]" in it -> MimeTypes.TEXT_SSA
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }
}
