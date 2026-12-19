package dev.alder

import android.net.Uri
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Language-only grouping, release/hash candidate scoring, HTTP download verification,
 * SMI->SRT conversion, and automatic PAL<->NTSC FPS desync correction for addon subtitles.
 */
object SmartSubtitlePicker {

    data class LanguageGroup(
        val code: String,
        val name: String,
        val candidates: List<Subtitle>,
    ) {
        val count: Int get() = candidates.size
    }

    data class VerifiedSub(
        val ext: String,
        val content: String,
        val cueCount: Int,
        val resyncNote: String?,
    )

    data class PickedSubtitle(
        val subtitle: Subtitle,
        val cueCount: Int,
        val resyncNote: String?,
        val sourceUrl: String,
    )

    private val isoMap: List<Triple<String, String, Set<String>>> = listOf(
        Triple("ko", "Korean", setOf("ko", "kor", "korean")),
        Triple("en", "English", setOf("en", "eng", "english")),
        Triple("ja", "Japanese", setOf("ja", "jpn", "japanese")),
        Triple("zh", "Chinese", setOf("zh", "chi", "zho", "chinese", "chs", "cht")),
        Triple("es", "Spanish", setOf("es", "spa", "spanish")),
        Triple("fr", "French", setOf("fr", "fre", "fra", "french")),
        Triple("de", "German", setOf("de", "ger", "deu", "german")),
        Triple("it", "Italian", setOf("it", "ita", "italian")),
        Triple("pt-br", "Portuguese (BR)", setOf("pob", "pt-br", "pb")),
        Triple("pt", "Portuguese", setOf("pt", "por", "portuguese")),
        Triple("ru", "Russian", setOf("ru", "rus", "russian")),
        Triple("ar", "Arabic", setOf("ar", "ara", "arabic")),
        Triple("hi", "Hindi", setOf("hi", "hin", "hindi")),
        Triple("nl", "Dutch", setOf("nl", "dut", "nld", "dutch")),
        Triple("pl", "Polish", setOf("pl", "pol", "polish")),
        Triple("tr", "Turkish", setOf("tr", "tur", "turkish")),
        Triple("vi", "Vietnamese", setOf("vi", "vie", "vietnamese")),
        Triple("th", "Thai", setOf("th", "tha", "thai")),
        Triple("id", "Indonesian", setOf("id", "ind", "indonesian")),
        Triple("sv", "Swedish", setOf("sv", "swe", "swedish")),
        Triple("no", "Norwegian", setOf("no", "nor", "nob", "nno", "norwegian")),
        Triple("da", "Danish", setOf("da", "dan", "danish")),
        Triple("fi", "Finnish", setOf("fi", "fin", "finnish")),
        Triple("el", "Greek", setOf("el", "gre", "ell", "greek")),
        Triple("he", "Hebrew", setOf("he", "heb", "hebrew")),
        Triple("cs", "Czech", setOf("cs", "cze", "ces", "czech")),
        Triple("hu", "Hungarian", setOf("hu", "hun", "hungarian")),
        Triple("ro", "Romanian", setOf("ro", "rum", "ron", "romanian")),
        Triple("uk", "Ukrainian", setOf("uk", "ukr", "ukrainian")),
    )

    private val knownGroups = setOf(
        "ntb", "flux", "syncopy", "tepes", "avs", "sparks", "evo", "cmrg",
        "yts", "yify", "monkee", "monke", "tbs", "kogi", "kraken", "fgt",
        "ion10", "rarbg", "psa", "mzabi", "nosferatu", "framestor", "epsilon",
        "tigole", "qxr", "successfulcrab", "playweb", "hulu", "amzn",
    )

    private val sources = listOf(
        "web-dl", "webdl", "webrip", "bluray", "blu-ray", "remux",
        "hdtv", "amzn", "nf", "dsnp", "atvp", "hulu", "max",
    )

    private val epRegex = Regex("s(\\d{1,2})e(\\d{1,2})", RegexOption.IGNORE_CASE)
    private val sdhRegex = Regex("\\b(sdh|hi|hearing[\\s._-]?impaired)\\b", RegexOption.IGNORE_CASE)
    private val mtRegex = Regex("\\b(machine|auto[\\s._-]?translated|mt)\\b", RegexOption.IGNORE_CASE)

    fun normalizeLang(lang: String): Pair<String, String> {
        val raw = lang.trim().lowercase(Locale.US)
        if (raw.isEmpty() || raw == "und") return "und" to "Unknown"
        isoMap.firstOrNull { raw in it.third }?.let { return it.first to it.second }
        val base = raw.split('-', '_').first()
        isoMap.firstOrNull { base in it.third }?.let { return it.first to it.second }
        val display = Locale.forLanguageTag(base).getDisplayLanguage(Locale.ENGLISH)
            .takeIf { it.isNotBlank() && !it.equals(base, ignoreCase = true) }
            ?: raw.uppercase(Locale.US)
        return base to display
    }

    fun groupByLanguage(subs: List<Subtitle>, preferredLang: String? = null): List<LanguageGroup> {
        val prefs = buildList {
            preferredLang?.let { add(normalizeLang(it).first) }
            add("en")
        }.filter { it != "und" }.distinct()

        val map = linkedMapOf<String, Pair<String, MutableList<Subtitle>>>()
        for (sub in subs) {
            val (code, name) = normalizeLang(sub.lang)
            val entry = map.getOrPut(code) { name to mutableListOf() }
            entry.second += sub
        }

        return map.entries.map { (code, pair) ->
            LanguageGroup(code, pair.first, pair.second)
        }.sortedWith(
            compareBy<LanguageGroup>(
                { val idx = prefs.indexOf(it.code); if (idx >= 0) idx else prefs.size },
                { it.code == "und" },
                { it.name },
            ),
        )
    }

    fun scoreCandidate(
        sub: Subtitle,
        releaseText: String?,
        videoId: String?,
        videoFps: Double? = null,
    ): Int {
        var score = 0
        if (sub.matchType.equals("h", ignoreCase = true)) score += 500
        if (sub.addon == "Stream") score += 180

        val subText = listOfNotNull(sub.releaseName, sub.releaseGroup)
            .joinToString(" ")
            .lowercase(Locale.US)
        val streamText = (releaseText ?: "").lowercase(Locale.US)

        if (subText.isNotEmpty() && streamText.isNotEmpty()) {
            val subTokens = subText.split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }.toSet()
            val streamTokens = streamText.split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }.toSet()

            if (knownGroups.any { it in subTokens && it in streamTokens }) score += 220
            for (src in sources) {
                val clean = src.replace("-", "")
                if ((src in subText || clean in subTokens) && (src in streamText || clean in streamTokens)) {
                    score += 120
                    break
                }
            }
            if (listOf("2160p", "1080p", "720p").any { it in subTokens && it in streamTokens }) score += 40
            val overlap = subTokens.count { it.length >= 3 && it in streamTokens } * 15
            score += overlap.coerceAtMost(120)
        }

        if (videoId != null && videoId.contains(':')) {
            val parts = videoId.split(':')
            val s = parts.getOrNull(1)?.toIntOrNull()
            val e = parts.getOrNull(2)?.toIntOrNull()
            val m = epRegex.find(subText)
            if (s != null && e != null && m != null) {
                val subS = m.groupValues[1].toIntOrNull()
                val subE = m.groupValues[2].toIntOrNull()
                score += if (subS == s && subE == e) 100 else -150
            }
        }

        if (videoFps != null && videoFps > 0.0 && sub.fpsMilli != null && sub.fpsMilli > 0) {
            val sfps = sub.fpsMilli / 1000.0
            if (abs(sfps - videoFps) <= 0.15) score += 80
        }

        if (sdhRegex.containsMatchIn(subText)) score -= 40
        if (mtRegex.containsMatchIn(subText)) score -= 40
        return score
    }

    fun rankCandidates(
        subs: List<Subtitle>,
        releaseText: String?,
        videoId: String?,
        videoFps: Double? = null,
    ): List<Subtitle> = subs
        .mapIndexed { idx, s -> Triple(s, idx, scoreCandidate(s, releaseText, videoId, videoFps)) }
        .sortedWith(compareByDescending<Triple<Subtitle, Int, Int>> { it.third }.thenBy { it.second })
        .map { it.first }

    private fun parseSrtTimestampMs(raw: String): Long? {
        val trimmed = raw.trim()
        val sepIdx = trimmed.indexOf(',').takeIf { it >= 0 } ?: trimmed.indexOf('.')
        if (sepIdx < 0) return null
        val hms = trimmed.substring(0, sepIdx).split(':')
        val msDigits = trimmed.substring(sepIdx + 1).takeWhile { it.isDigit() }
        if (msDigits.isEmpty() || hms.size !in 2..3) return null
        val p1 = hms[0].trim().toLongOrNull() ?: return null
        val p2 = hms[1].trim().toLongOrNull() ?: return null
        val (h, m, sec) = if (hms.size == 3) {
            val p3 = hms[2].trim().toLongOrNull() ?: return null
            Triple(p1, p2, p3)
        } else {
            Triple(0L, p1, p2)
        }
        val ms = when (msDigits.length) {
            1 -> msDigits.toLong() * 100L
            2 -> msDigits.toLong() * 10L
            else -> msDigits.substring(0, 3).toLong()
        }
        return h * 3_600_000L + m * 60_000L + sec * 1_000L + ms
    }

    private fun formatSrtTime(ms: Long): String {
        val h = ms / 3_600_000L
        val m = (ms % 3_600_000L) / 60_000L
        val s = (ms % 60_000L) / 1_000L
        val rem = ms % 1_000L
        return "%02d:%02d:%02d,%03d".format(Locale.US, h, m, s, rem)
    }

    private fun formatVttTime(ms: Long): String {
        val h = ms / 3_600_000L
        val m = (ms % 3_600_000L) / 60_000L
        val s = (ms % 60_000L) / 1_000L
        val rem = ms % 1_000L
        return "%02d:%02d:%02d.%03d".format(Locale.US, h, m, s, rem)
    }

    fun verifyAndPrepare(
        bytes: ByteArray,
        videoDurationMs: Long = 0L,
        videoFps: Double? = null,
        subFpsMilli: Int? = null,
    ): Result<VerifiedSub> {
        if (bytes.isEmpty()) return Result.failure(IllegalArgumentException("Empty subtitle"))
        val decoded = SmiConverter.decodeBytes(bytes)
        val trimmed = decoded.trimStart()
        val head = trimmed.take(128).lowercase(Locale.US)
        if (head.startsWith("<!doctype") || head.startsWith("<html") || head.startsWith("{\"error")) {
            return Result.failure(IllegalArgumentException("Subtitle host returned an error page"))
        }

        val lower = decoded.lowercase(Locale.US)
        if ("[script info]" in lower && "dialogue:" in lower) {
            val cues = decoded.lineSequence().count { it.trimStart().lowercase(Locale.US).startsWith("dialogue:") }
            if (cues < 5) return Result.failure(IllegalArgumentException("Too few ASS cues ($cues)"))
            return Result.success(VerifiedSub("ass", decoded, cues, null))
        }

        val isSmi = "<sami" in lower || "<sync " in lower
        val normalized = if (isSmi) SmiConverter.toSrt(decoded) else decoded
        val isVtt = !isSmi && trimmed.startsWith("WEBVTT")
        val ext = if (isVtt) "vtt" else "srt"

        var cueCount = 0
        var maxEndMs = 0L
        val lines = normalized.lines()
        for (line in lines) {
            val arrow = line.indexOf("-->")
            if (arrow > 0) {
                val left = line.substring(0, arrow)
                val right = line.substring(arrow + 3).trimStart().takeWhile { !it.isWhitespace() }
                val start = parseSrtTimestampMs(left)
                val end = parseSrtTimestampMs(right)
                if (start != null && end != null) {
                    cueCount++
                    if (end > maxEndMs) maxEndMs = end
                }
            }
        }
        if (cueCount < 5) return Result.failure(IllegalArgumentException("Too few valid cues ($cueCount)"))

        val durSec = videoDurationMs / 1000.0
        val lastSec = maxEndMs / 1000.0
        if (durSec > 60.0 && (lastSec < durSec * 0.25 || lastSec > durSec * 1.45)) {
            return Result.failure(IllegalArgumentException("Runtime mismatch (${lastSec.toInt()}s vs ${durSec.toInt()}s)"))
        }

        var scaleNote: Pair<Double, String>? = null
        if (videoFps != null && videoFps > 1.0 && subFpsMilli != null && subFpsMilli > 1000) {
            val sfps = subFpsMilli / 1000.0
            scaleNote = when {
                abs(sfps - 25.0) < 0.1 && abs(videoFps - 23.976) < 0.15 -> (25.0 / 23.976) to "Auto-synced 25→23.976fps"
                abs(sfps - 23.976) < 0.15 && abs(videoFps - 25.0) < 0.1 -> (23.976 / 25.0) to "Auto-synced 23.976→25fps"
                abs(sfps - 25.0) < 0.1 && abs(videoFps - 24.0) < 0.1 -> (25.0 / 24.0) to "Auto-synced 25→24fps"
                abs(sfps - 24.0) < 0.1 && abs(videoFps - 25.0) < 0.1 -> (24.0 / 25.0) to "Auto-synced 24→25fps"
                else -> null
            }
        } else if (durSec > 120.0 && videoFps != null && videoFps > 1.0) {
            val ratio = lastSec / durSec
            scaleNote = when {
                ratio in 0.935..0.970 && abs(videoFps - 23.976) < 0.15 -> (25.0 / 23.976) to "Auto-synced 25→23.976fps"
                ratio in 1.030..1.065 && abs(videoFps - 25.0) < 0.1 -> (23.976 / 25.0) to "Auto-synced 23.976→25fps"
                else -> null
            }
        }

        if (scaleNote == null) {
            return Result.success(VerifiedSub(ext, normalized, cueCount, null))
        }

        val (scale, note) = scaleNote
        val rescaled = buildString(normalized.length + 64) {
            for (line in lines) {
                val arrow = line.indexOf("-->")
                if (arrow > 0) {
                    val left = line.substring(0, arrow)
                    val rightAll = line.substring(arrow + 3).trimStart()
                    val splitIdx = rightAll.indexOfFirst { it.isWhitespace() }
                    val rightTs = if (splitIdx >= 0) rightAll.substring(0, splitIdx) else rightAll
                    val rightRest = if (splitIdx >= 0) rightAll.substring(splitIdx).trim() else ""
                    val start = parseSrtTimestampMs(left)
                    val end = parseSrtTimestampMs(rightTs)
                    if (start != null && end != null) {
                        val ns = (start * scale).roundToLong()
                        val ne = (end * scale).roundToLong().coerceAtLeast(ns + 200L)
                        append(if (isVtt) formatVttTime(ns) else formatSrtTime(ns))
                        append(" --> ")
                        append(if (isVtt) formatVttTime(ne) else formatSrtTime(ne))
                        if (rightRest.isNotEmpty()) append(' ').append(rightRest)
                        append('\n')
                        continue
                    }
                }
                append(line).append('\n')
            }
        }
        return Result.success(VerifiedSub(ext, rescaled, cueCount, note))
    }

    fun pickBestVerified(
        cacheDir: File,
        candidates: List<Subtitle>,
        releaseText: String?,
        videoId: String?,
        videoDurationMs: Long,
        videoFps: Double? = null,
        skipUrls: Set<String> = emptySet(),
    ): PickedSubtitle? {
        val rankedAll = rankCandidates(candidates, releaseText, videoId, videoFps)
        val filtered = rankedAll.filterNot { it.url in skipUrls }.ifEmpty { rankedAll }
        val outDir = File(cacheDir, "verified_subs").apply { mkdirs() }

        for (candidate in filtered.take(6)) {
            val bytes = runCatching {
                if (candidate.url.startsWith("file://")) {
                    File(Uri.parse(candidate.url).path ?: continue).readBytes()
                } else {
                    val conn = java.net.URL(candidate.url).openConnection() as java.net.HttpURLConnection
                    conn.connectTimeout = 5_000
                    conn.readTimeout = 6_000
                    conn.instanceFollowRedirects = true
                    conn.setRequestProperty("User-Agent", "Alder/1.0")
                    if (conn.responseCode !in 200..299) {
                        conn.disconnect()
                        return@runCatching null
                    }
                    conn.inputStream.use { it.readBytes() }.also { conn.disconnect() }
                }
            }.getOrNull() ?: continue

            val verified = verifyAndPrepare(bytes, videoDurationMs, videoFps, candidate.fpsMilli).getOrNull() ?: continue
            val outFile = File(outDir, "sub_${candidate.url.hashCode().toUInt()}.${verified.ext}")
            outFile.writeText(verified.content, Charsets.UTF_8)
            val localSub = candidate.copy(url = Uri.fromFile(outFile).toString())
            return PickedSubtitle(localSub, verified.cueCount, verified.resyncNote, candidate.url)
        }
        return null
    }
}
