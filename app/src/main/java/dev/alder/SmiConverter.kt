package dev.alder

import java.nio.charset.Charset

/**
 * Decodes SAMI (`.smi` / `.sami`) subtitle files (UTF-8, UTF-16, or Korean CP949/EUC-KR)
 * and converts `<SYNC Start=...>` cues into standard SubRip (`.srt`).
 */
object SmiConverter {
    private val commentRegex = Regex("<!--.*?-->", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val headRegex = Regex("<head\\b[^>]*>.*?</head>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val styleRegex = Regex("<style\\b[^>]*>.*?</style>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val blockCommentRegex = Regex("<comment\\b[^>]*>.*?</comment>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val syncRegex = Regex(
        "<sync\\b[^>]*?\\bstart\\s*=\\s*[\"']?(\\d+)[\"']?[^>]*>",
        RegexOption.IGNORE_CASE,
    )
    private val brRegex = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val tagRegex = Regex("<[^>]+>")
    private val numericEntityRegex = Regex("&#(\\d+);")
    private val hexEntityRegex = Regex("&#x([0-9a-fA-F]+);")

    fun decodeBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        if (isValidUtf8(bytes)) {
            return String(bytes, Charsets.UTF_8)
        }
        val cp949 = runCatching { Charset.forName("x-windows-949") }.getOrNull()
            ?: runCatching { Charset.forName("EUC-KR") }.getOrNull()
        if (cp949 != null) {
            return String(bytes, cp949)
        }
        return String(bytes, Charsets.ISO_8859_1)
    }

    private fun isValidUtf8(bytes: ByteArray): Boolean {
        var i = 0
        while (i < bytes.size) {
            val b = bytes[i].toInt() and 0xFF
            val follow = when {
                b <= 0x7F -> 0
                b in 0xC2..0xDF -> 1
                b in 0xE0..0xEF -> 2
                b in 0xF0..0xF4 -> 3
                else -> return false
            }
            if (i + follow >= bytes.size) return false
            for (j in 1..follow) {
                val c = bytes[i + j].toInt() and 0xFF
                if ((c and 0xC0) != 0x80) return false
            }
            i += follow + 1
        }
        return true
    }

    fun toSrt(smi: String): String {
        val cleaned = smi
            .replace(commentRegex, "")
            .replace(headRegex, "")
            .replace(styleRegex, "")
            .replace(blockCommentRegex, "")

        val matches = syncRegex.findAll(cleaned).toList()
        if (matches.isEmpty()) return ""

        data class Cue(val startMs: Long, val endMs: Long, val text: String)
        val cues = mutableListOf<Cue>()

        for (i in matches.indices) {
            val m = matches[i]
            val startMs = m.groupValues[1].toLongOrNull() ?: continue
            val bodyStart = m.range.last + 1
            val bodyEnd = if (i + 1 < matches.size) matches[i + 1].range.first else cleaned.length
            val rawBody = cleaned.substring(bodyStart, bodyEnd)
            val text = cleanCueBody(rawBody)
            if (text.isEmpty()) continue

            val nextMs = if (i + 1 < matches.size) {
                matches[i + 1].groupValues[1].toLongOrNull() ?: (startMs + 4_000L)
            } else {
                startMs + 4_000L
            }
            val dur = (nextMs - startMs).coerceIn(500L, 10_000L)
            cues += Cue(startMs, startMs + dur, text)
        }

        if (cues.isEmpty()) return ""
        return buildString {
            cues.forEachIndexed { idx, cue ->
                if (idx > 0) append('\n')
                append(idx + 1).append('\n')
                append(formatSrtTime(cue.startMs)).append(" --> ").append(formatSrtTime(cue.endMs)).append('\n')
                append(cue.text).append('\n')
            }
        }
    }

    private fun cleanCueBody(raw: String): String {
        val withNewlines = raw
            .replace("\r", "")
            .replace("\n", "")
            .replace(brRegex, "\n")
            .replace(tagRegex, "")
        val decoded = decodeEntities(withNewlines)
        return decoded
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun decodeEntities(s: String): String {
        var out = s
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&apos;", "'", ignoreCase = true)
            .replace("&#39;", "'")
        out = hexEntityRegex.replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value
        }
        out = numericEntityRegex.replace(out) { m ->
            m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
        }
        return out
    }

    private fun formatSrtTime(ms: Long): String {
        val h = ms / 3_600_000L
        val m = (ms % 3_600_000L) / 60_000L
        val s = (ms % 60_000L) / 1_000L
        val rem = ms % 1_000L
        return "%02d:%02d:%02d,%03d".format(java.util.Locale.US, h, m, s, rem)
    }
}
