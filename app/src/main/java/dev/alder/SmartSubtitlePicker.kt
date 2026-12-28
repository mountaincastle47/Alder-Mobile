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
        val content: String = "",
    )

    private val isoMap: List<Triple<String, String, Set<String>>> = listOf(
        Triple("ko", "Korean", setOf("ko", "kor", "korean")),
        Triple("en", "English", setOf("en", "eng", "english")),
        Triple("ja", "Japanese", setOf("ja", "jpn", "japanese")),
        Triple("zh", "Chinese", setOf("zh", "chi", "zho", "chinese", "chs", "cht", "zht", "zhe", "zhc")),
        Triple("es", "Spanish", setOf("es", "spa", "spl", "spanish")),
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
        Triple("af", "Afrikaans", setOf("af", "afr", "afrikaans")),
        Triple("sq", "Albanian", setOf("sq", "alb", "sqi", "albanian")),
        Triple("bn", "Bengali", setOf("bn", "ben", "bengali")),
        Triple("bg", "Bulgarian", setOf("bg", "bul", "bulgarian")),
        Triple("ca", "Catalan", setOf("ca", "cat", "catalan")),
        Triple("hr", "Croatian", setOf("hr", "hrv", "croatian")),
        Triple("et", "Estonian", setOf("et", "est", "estonian")),
        Triple("is", "Icelandic", setOf("is", "ice", "isl", "icelandic")),
        Triple("lv", "Latvian", setOf("lv", "lav", "latvian")),
        Triple("lt", "Lithuanian", setOf("lt", "lit", "lithuanian")),
        Triple("ms", "Malay", setOf("ms", "may", "msa", "malay")),
        Triple("fa", "Persian", setOf("fa", "per", "fas", "persian")),
        Triple("sr", "Serbian", setOf("sr", "srp", "serbian")),
        Triple("sk", "Slovak", setOf("sk", "slo", "slk", "slovak")),
        Triple("sl", "Slovenian", setOf("sl", "slv", "slovenian")),
        Triple("tl", "Tagalog", setOf("tl", "tgl", "tagalog", "fil")),
        Triple("ta", "Tamil", setOf("ta", "tam", "tamil")),
        Triple("te", "Telugu", setOf("te", "tel", "telugu")),
        Triple("ur", "Urdu", setOf("ur", "urd", "urdu")),
    )

    private val knownGroups = setOf(
        "ntb", "flux", "syncopy", "tepes", "avs", "sparks", "evo", "cmrg",
        "yts", "yify", "monkee", "monke", "tbs", "kogi", "kraken", "fgt",
        "ion10", "rarbg", "psa", "mzabi", "nosferatu", "framestor", "epsilon",
        "tigole", "qxr", "successfulcrab", "playweb", "hulu", "amzn",
        "atvp", "dsnp", "nf", "hmax", "pcok", "hone", "sylix", "smurf",
        "rmteam", "megusta", "nogrp", "bitor", "glhf", "sic", "roen",
        "strife", "monolith", "vyndros", "d3g", "cinefeel",
        "bone", "ethel", "edith", "naisu", "cakes", "peculate", "ggez", "mixed",
        "kitsune", "subsplease", "erai", "judas", "asw",
    )

    private val strictSourceTokens = listOf(
        "web-dl", "webdl", "webrip", "bluray", "blu-ray", "remux", "hdtv",
    )

    private fun matchKnownGroup(text: String): String? {
        val toks = text.lowercase(Locale.US).split(Regex("[^a-z0-9]+"))
        for (t in toks) {
            if (t.length >= 2 && t in knownGroups) return t
        }
        return null
    }

    private fun matchKnownSource(text: String): String? {
        val lower = text.lowercase(Locale.US)
        val toks = lower.split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }.toSet()
        for (src in strictSourceTokens) {
            val clean = src.replace("-", "")
            if (src in lower || clean in toks) return clean
        }
        return null
    }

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
            preferredLang
                ?.split(',', ';')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.forEach { add(normalizeLang(it).first) }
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

    /**
     * Filter grouped addon subtitles to only the user's preferred languages (plus any [activeLangCode]).
     * Falls back to all [groups] if none of the preferred languages are available.
     */
    fun filterGroupsToPreferred(
        groups: List<LanguageGroup>,
        preferredLangsCsv: String?,
        activeLangCode: String? = null,
    ): List<LanguageGroup> {
        val prefSet = preferredLangsCsv
            ?.split(',', ';')
            ?.map { normalizeLang(it.trim()).first }
            ?.filter { it.isNotEmpty() && it != "und" }
            ?.toSet()
            .orEmpty()
        if (prefSet.isEmpty()) return groups
        val active = activeLangCode?.trim()?.lowercase(Locale.US)
        val filtered = groups.filter { g ->
            g.code in prefSet || (active != null && g.code.lowercase(Locale.US) == active)
        }
        return if (filtered.isNotEmpty()) filtered else groups
    }

    /**
     * Pick which addon subtitle language group should auto-load based on per-title memory
     * and Settings priority order. Returns null when subtitles were explicitly turned off,
     * or when the currently active embedded track already has equal or higher priority.
     */
    fun pickAutoSubtitleGroup(
        langGroups: List<LanguageGroup>,
        preferredLangsCsv: String?,
        rememberedSubLang: String?,
        activeEmbeddedLang: String?,
    ): LanguageGroup? {
        val rem = rememberedSubLang?.trim()?.lowercase(Locale.US).orEmpty()
        if (rem == "off") return null

        val priority = buildList {
            if (rem.isNotEmpty()) {
                val remCode = normalizeLang(rem).first
                if (remCode != "und") add(remCode)
            }
            preferredLangsCsv
                ?.split(',', ';')
                ?.map { normalizeLang(it.trim()).first }
                ?.filter { it.isNotEmpty() && it != "und" }
                ?.forEach { add(it) }
        }.distinct()
        if (priority.isEmpty()) return null

        val embCode = activeEmbeddedLang?.let { normalizeLang(it).first }.orEmpty()
        val embIdx = if (embCode.isNotEmpty() && embCode != "und") priority.indexOf(embCode) else -1
        val effectiveEmbRank = if (embIdx >= 0) embIdx else Int.MAX_VALUE

        for (i in priority.indices) {
            val match = langGroups.firstOrNull { it.code == priority[i] }
            if (match != null) {
                return if (i < effectiveEmbRank) match else null
            }
        }
        return null
    }

    fun scoreCandidate(
        sub: Subtitle,
        releaseText: String?,
        videoId: String?,
        videoFps: Double? = null,
        titleName: String? = null,
    ): Int {
        var score = 0
        val isHash = sub.matchType.equals("h", ignoreCase = true)
        if (isHash) score += 500
        if (sub.addon == "Stream") score += 180

        val urlTail = runCatching {
            java.net.URLDecoder.decode(sub.url.substringBefore('?').substringAfterLast('/'), "UTF-8")
        }.getOrDefault(sub.url.substringBefore('?').substringAfterLast('/'))
        val subText = listOfNotNull(sub.releaseName, sub.releaseGroup, urlTail)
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
            val streamIsHd = Regex("\\b(2160p|1080p|720p|bluray|blu-ray|remux|web-dl|webdl|webrip)\\b").containsMatchIn(streamText)
            val subIsLow = Regex("\\b(dvdscr|dvd-scr|cam|camrip|hdcam|ts|telesync|r5|xvid|divx|tc|screener)\\b").containsMatchIn(subText)
            if (streamIsHd && subIsLow) score -= 250
            val overlap = subTokens.count { it.length >= 3 && it in streamTokens } * 15
            score += overlap.coerceAtMost(120)
        }

        if (!isHash && !titleName.isNullOrBlank()) {
            val stop = setOf("the", "and", "for", "with", "from", "of", "in", "on", "at", "to", "a", "an")
            val tToks = titleName.lowercase(Locale.US).replace(Regex("[^a-z0-9\\s]"), " ")
                .split(Regex("\\s+")).filter { it.length >= 2 && it !in stop }
            val nMeta = listOfNotNull(sub.releaseName, sub.releaseGroup).joinToString(" ").lowercase(Locale.US)
            val nToks = nMeta.replace(Regex("[^a-z0-9\\s]"), " ")
                .split(Regex("\\s+")).filter { it.length >= 2 && it !in stop }.toSet()
            if (tToks.size >= 2 && nToks.size >= 2 && tToks.none { it in nToks }) {
                score -= 1_500
            }
        }

        if (videoId != null && videoId.contains(':')) {
            val parts = videoId.split(':')
            val s = parts.getOrNull(parts.size - 2)?.toIntOrNull()
            val e = parts.getOrNull(parts.size - 1)?.toIntOrNull()
            val m = epRegex.find(subText) ?: Regex("\\b(\\d{1,2})x(\\d{1,4})\\b", RegexOption.IGNORE_CASE).find(subText)
            if (s != null && e != null) {
                if (m != null) {
                    val subS = m.groupValues[1].toIntOrNull()
                    val subE = m.groupValues[2].toIntOrNull()
                    score += if (subS == s && subE == e) 200 else -10_000
                } else {
                    val sm = Regex("\\b(?:season[\\s._-]*(\\d{1,2})|s(\\d{2}))\\b", RegexOption.IGNORE_CASE).find(subText)
                    val subS = sm?.let { (it.groupValues[1].ifEmpty { it.groupValues[2] }).toIntOrNull() }
                    if (subS != null && subS != s) score -= 10_000
                }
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
        titleName: String? = null,
    ): List<Subtitle> {
        val scored = subs.mapIndexed { idx, s -> Triple(s, idx, scoreCandidate(s, releaseText, videoId, videoFps, titleName)) }
        val filtered = if (scored.any { it.third > -5_000 }) scored.filter { it.third > -5_000 } else scored
        return filtered
            .sortedWith(compareByDescending<Triple<Subtitle, Int, Int>> { it.third }.thenBy { it.second })
            .map { it.first }
    }

    /**
     * Pick the best reference subtitle across ALL languages for pre-load cross-correlation:
     * Priority 1: `m == "h"` exact OpenSubtitles hash match.
     * Priority 2: Inline `"Stream"` subtitle bundled with the stream itself.
     * Priority 3 (strict Tier-1B): exact release-group AND exact source match (only when
     * target is NOT already `m == "h"` and does NOT already match both group and source).
     */
    fun pickBestReference(
        allSubs: List<Subtitle>,
        targetUrl: String,
        releaseText: String?,
        videoId: String?,
        videoFps: Double? = null,
    ): Subtitle? {
        allSubs.firstOrNull { it.url != targetUrl && it.matchType.equals("h", true) }?.let { return it }
        allSubs.firstOrNull { it.url != targetUrl && it.addon == "Stream" }?.let { return it }

        val streamText = releaseText?.lowercase(Locale.US) ?: return null
        val streamGrp = matchKnownGroup(streamText) ?: return null
        val streamSrc = matchKnownSource(streamText) ?: return null

        val targetSub = allSubs.firstOrNull { it.url == targetUrl }
        if (targetSub != null) {
            if (targetSub.matchType.equals("h", true)) return null
            val tgtText = listOfNotNull(targetSub.releaseName, targetSub.releaseGroup)
                .joinToString(" ")
                .lowercase(Locale.US)
            if (matchKnownGroup(tgtText) == streamGrp && matchKnownSource(tgtText) == streamSrc) {
                return null
            }
        }

        val epParts = videoId?.split(':')
        val expectedS = if (epParts != null && epParts.size >= 3) epParts[epParts.size - 2].toIntOrNull() else null
        val expectedE = if (epParts != null && epParts.size >= 3) epParts[epParts.size - 1].toIntOrNull() else null
        val epRegex = Regex("s(\\d{1,2})e(\\d{1,2})", RegexOption.IGNORE_CASE)
        val lowSrcRegex = Regex("\\b(dvdscr|dvd-scr|cam|camrip|hdcam|ts|telesync|r5|xvid|divx|tc|screener)\\b", RegexOption.IGNORE_CASE)

        var best: Subtitle? = null
        var bestScore = Int.MIN_VALUE
        for (s in allSubs) {
            if (s.url == targetUrl) continue
            val subText = listOfNotNull(s.releaseName, s.releaseGroup)
                .joinToString(" ")
                .lowercase(Locale.US)
            if (subText.isEmpty() || lowSrcRegex.containsMatchIn(subText)) continue
            if (matchKnownGroup(subText) != streamGrp || matchKnownSource(subText) != streamSrc) continue
            if (expectedS != null && expectedE != null) {
                val m = epRegex.find(subText)
                if (m != null) {
                    val ss = m.groupValues[1].toIntOrNull()
                    val ee = m.groupValues[2].toIntOrNull()
                    if (ss != expectedS || ee != expectedE) continue
                }
            }
            val sc = scoreCandidate(s, releaseText, videoId, videoFps)
            if (sc > bestScore) {
                bestScore = sc
                best = s
            }
        }
        return best
    }

    /**
     * Tier 1C consensus reference candidates when no exact hash / Stream / release-group+source
     * match exists (e.g., Apple TV+ Slow Horses Korean subs with no embedded English track).
     */
    fun pickConsensusReferenceCandidates(
        allSubs: List<Subtitle>,
        targetUrl: String,
        originalLang: String?,
        releaseText: String?,
        videoId: String?,
        limit: Int = 3,
    ): List<Subtitle> {
        val targetSub = allSubs.firstOrNull { it.url == targetUrl }
        val origNorm = normalizeLang(originalLang?.ifBlank { "en" } ?: "en").first
        if (targetSub != null && normalizeLang(targetSub.lang).first == origNorm) {
            return emptyList()
        }
        val badRegex = Regex("\\b(dvdscr|dvd-scr|cam|camrip|hdcam|ts|telesync|r5|xvid|divx|tc|screener|forced|signs|songs)\\b", RegexOption.IGNORE_CASE)
        val seen = HashSet<String>()
        val filtered = ArrayList<Subtitle>()
        for (s in allSubs) {
            if (s.url.isEmpty() || s.url == targetUrl || !seen.add(s.url)) continue
            if (normalizeLang(s.lang).first != origNorm) continue
            val text = listOfNotNull(s.releaseName, s.releaseGroup).joinToString(" ").lowercase(Locale.US)
            if (text.isNotEmpty() && badRegex.containsMatchIn(text)) continue
            filtered.add(s)
        }
        return rankCandidates(filtered, releaseText, videoId).take(limit.coerceAtLeast(1))
    }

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

    fun validateTargetScript(text: String, lang: String?): Boolean {
        if (lang.isNullOrBlank()) return true
        val base = lang.trim().lowercase(Locale.US).split('-', '_').first()
        val letters = text.count { it.isLetter() }
        if (letters < 50) return true
        val rangeCheck: (Char) -> Boolean = when (base) {
            "ko", "kor", "korean" -> { c -> c in '\uAC00'..'\uD7A3' || c in '\u3131'..'\u318E' }
            "ja", "jpn", "japanese" -> { c -> c in '\u3040'..'\u30FF' || c in '\u4E00'..'\u9FFF' }
            "zh", "zho", "chi", "chinese", "chs", "cht" -> { c -> c in '\u4E00'..'\u9FFF' }
            "ru", "rus", "uk", "ukr", "bg" -> { c -> c in '\u0400'..'\u04FF' }
            "ar", "ara", "fa", "per" -> { c -> c in '\u0600'..'\u06FF' }
            "th", "tha" -> { c -> c in '\u0E00'..'\u0E7F' }
            "he", "heb" -> { c -> c in '\u0590'..'\u05FF' }
            "el", "gre", "ell" -> { c -> c in '\u0370'..'\u03FF' }
            else -> return true
        }
        return text.count(rangeCheck) >= 5
    }

    fun verifyAndPrepare(
        bytes: ByteArray,
        videoDurationMs: Long = 0L,
        videoFps: Double? = null,
        subFpsMilli: Int? = null,
        lang: String? = null,
        sencHint: String? = null,
    ): Result<VerifiedSub> {
        if (bytes.isEmpty()) return Result.failure(IllegalArgumentException("Empty subtitle"))
        val unpacked = runCatching { SubtitleFiles.unpack(bytes) }.getOrDefault(bytes)
        val decoded = SubtitleDecoder.decode(unpacked, lang, sencHint)
        val trimmed = decoded.trimStart()
        val head = trimmed.take(128).lowercase(Locale.US)
        if (head.startsWith("<!doctype") || head.startsWith("<html") || head.startsWith("{\"error")) {
            return Result.failure(IllegalArgumentException("Subtitle host returned an error page"))
        }

        val lower = decoded.lowercase(Locale.US)
        if ("[script info]" in lower && "dialogue:" in lower) {
            val cues = decoded.lineSequence().count { it.trimStart().lowercase(Locale.US).startsWith("dialogue:") }
            if (cues < 5) return Result.failure(IllegalArgumentException("Too few ASS cues ($cues)"))
            if (!validateTargetScript(decoded, lang)) return Result.failure(IllegalArgumentException("Script mismatch for $lang"))
            return Result.success(VerifiedSub("ass", decoded, cues, null))
        }

        val isSmi = "<sami" in lower || "<sync " in lower
        val normalized = if (isSmi) SmiConverter.toSrt(decoded) else decoded
        if (!validateTargetScript(normalized, lang)) {
            return Result.failure(IllegalArgumentException("Script mismatch for $lang"))
        }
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

    fun computeHashFromChunks(totalSize: Long, head: ByteArray, tail: ByteArray): String {
        var hash = totalSize
        fun addChunk(buf: ByteArray) {
            val limit = buf.size - (buf.size % 8)
            var i = 0
            while (i < limit) {
                var v = 0L
                for (b in 0 until 8) {
                    v = v or ((buf[i + b].toLong() and 0xFFL) shl (b * 8))
                }
                hash += v
                i += 8
            }
        }
        addChunk(head)
        addChunk(tail)
        return "%016x".format(Locale.US, hash)
    }

    fun computeOpenSubtitlesHash(url: String, headers: Map<String, String> = emptyMap()): Pair<String, Long>? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        return runCatching {
            fun fetchRange(targetUrl: String, range: String): Triple<String, String?, ByteArray>? {
                val conn = java.net.URL(targetUrl).openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 1_800
                conn.readTimeout = 1_800
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", "Alder/1.0")
                conn.setRequestProperty("Range", range)
                headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                val code = conn.responseCode
                if (code != 206) {
                    conn.disconnect()
                    return null
                }
                val finalUrl = conn.url?.toString() ?: targetUrl
                val contentRange = conn.getHeaderField("Content-Range")
                val bytes = conn.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (out.size() < 65_536) {
                        val n = input.read(buf, 0, minOf(buf.size, 65_536 - out.size()))
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
                conn.disconnect()
                return Triple(finalUrl, contentRange, bytes)
            }

            val (finalUrl, cr, head) = fetchRange(url, "bytes=0-65535") ?: return@runCatching null
            if (head.size < 65_536) return@runCatching null
            val totalSize = cr?.substringAfterLast('/')?.trim()?.toLongOrNull() ?: return@runCatching null
            if (totalSize < 131_072L) return@runCatching null

            val tailStart = totalSize - 65_536L
            val tailEnd = totalSize - 1L
            val (_, _, tail) = fetchRange(finalUrl, "bytes=$tailStart-$tailEnd") ?: return@runCatching null
            if (tail.size < 65_536) return@runCatching null

            computeHashFromChunks(totalSize, head, tail) to totalSize
        }.getOrNull()
    }

    private fun collectCueIntervalsMs(text: String): List<Pair<Long, Long>> {
        val list = ArrayList<Pair<Long, Long>>()
        for (line in text.lines()) {
            val arrow = line.indexOf("-->")
            if (arrow > 0) {
                val left = line.substring(0, arrow)
                val right = line.substring(arrow + 3).trimStart().takeWhile { !it.isWhitespace() }
                val start = parseSrtTimestampMs(left)
                val end = parseSrtTimestampMs(right)
                if (start != null && end != null && end > start + 80L && (end - start) <= 25_000L) {
                    list += start to end
                }
            }
        }
        list.sortBy { it.first }
        return list
    }

    private fun mergeIntervalsMs(intervals: List<Pair<Long, Long>>): Pair<List<Pair<Long, Long>>, Long> {
        if (intervals.isEmpty()) return emptyList<Pair<Long, Long>>() to 0L
        val sorted = intervals.sortedBy { it.first }
        val out = ArrayList<Pair<Long, Long>>(sorted.size)
        var cs = sorted[0].first
        var ce = sorted[0].second
        for (i in 1 until sorted.size) {
            val (s, e) = sorted[i]
            if (s <= ce + 20L) {
                if (e > ce) ce = e
            } else {
                out.add(cs to ce)
                cs = s
                ce = e
            }
        }
        out.add(cs to ce)
        var total = 0L
        for ((s, e) in out) total += (e - s)
        return out to total
    }

    private fun subsampleCues(cues: List<Pair<Long, Long>>, maxCues: Int): List<Pair<Long, Long>> {
        if (cues.size <= maxCues) return cues
        val step = cues.size.toDouble() / maxCues.toDouble()
        return List(maxCues) { i -> cues[(i * step).toInt()] }
    }

    private fun mergeSortedIntervalsMs(intervals: List<Pair<Long, Long>>, offsetMs: Long): Pair<List<Pair<Long, Long>>, Long> {
        if (intervals.isEmpty()) return emptyList<Pair<Long, Long>>() to 0L
        val out = ArrayList<Pair<Long, Long>>(intervals.size)
        var cs = intervals[0].first + offsetMs
        var ce = intervals[0].second + offsetMs
        for (i in 1 until intervals.size) {
            val s = intervals[i].first + offsetMs
            val e = intervals[i].second + offsetMs
            if (s <= ce + 20L) {
                if (e > ce) ce = e
            } else {
                out.add(cs to ce)
                cs = s
                ce = e
            }
        }
        out.add(cs to ce)
        var total = 0L
        for ((s, e) in out) total += (e - s)
        return out to total
    }

    private fun speechF1ScoreMs(
        refMerged: List<Pair<Long, Long>>,
        refTotal: Long,
        refStarts: LongArray,
        targetScaled: List<Pair<Long, Long>>,
        offsetMs: Long,
    ): Pair<Double, Double> {
        if (refMerged.isEmpty() || targetScaled.isEmpty()) return 0.0 to 0.0
        val (tMerged, tTotal) = mergeSortedIntervalsMs(targetScaled, offsetMs)

        var overlap = 0L
        var i = 0
        var j = 0
        while (i < refMerged.size && j < tMerged.size) {
            val a = refMerged[i]
            val b = tMerged[j]
            val s = maxOf(a.first, b.first)
            val e = minOf(a.second, b.second)
            if (e > s) overlap += (e - s)
            if (a.second < b.second) i++ else j++
        }
        val f1 = (2.0 * overlap.toDouble()) / ((refTotal + tTotal).toDouble() + 1e-6)

        var startSum = 0.0
        var startW = 0.0
        var rIdx = 0
        for (ti in targetScaled.indices) {
            val ts = targetScaled[ti].first
            val isTurn = ti == 0 || (ts - targetScaled[ti - 1].second) >= 400L
            val w = if (isTurn) 2.0 else 1.0
            val s = ts + offsetMs
            while (rIdx + 1 < refStarts.size && refStarts[rIdx + 1] < s) rIdx++
            var bestErr = abs(s - refStarts[rIdx])
            if (rIdx + 1 < refStarts.size) bestErr = minOf(bestErr, abs(s - refStarts[rIdx + 1]))
            if (bestErr < 450L) startSum += w * (1.0 - (bestErr.toDouble() / 450.0))
            startW += w
        }
        val startMatch = if (startW > 0.0) startSum / startW else 0.0
        return (0.50 * f1 + 0.50 * startMatch) to f1
    }

    private fun refineOffsetWeightedMedianMs(
        refStarts: LongArray,
        targetScaled: List<Pair<Long, Long>>,
        baseOffsetMs: Long,
    ): Long {
        if (refStarts.isEmpty() || targetScaled.size < 4) return baseOffsetMs
        val residuals = ArrayList<Pair<Long, Double>>()
        var rIdx = 0
        for (ti in targetScaled.indices) {
            val ts = targetScaled[ti].first
            val isTurn = ti == 0 || (ts - targetScaled[ti - 1].second) >= 400L
            val w = if (isTurn) 2.0 else 1.0
            val s = ts + baseOffsetMs
            while (rIdx + 1 < refStarts.size && refStarts[rIdx + 1] < s) rIdx++
            var bestR = refStarts[rIdx] - s
            if (rIdx + 1 < refStarts.size) {
                val r2 = refStarts[rIdx + 1] - s
                if (abs(r2) < abs(bestR)) bestR = r2
            }
            if (abs(bestR) <= 450L) residuals.add(bestR to w)
        }
        if (residuals.size < 3) return baseOffsetMs
        residuals.sortBy { it.first }
        val med = residuals[residuals.size / 2].first
        val devs = LongArray(residuals.size) { abs(residuals[it].first - med) }.apply { sort() }
        val mad = devs[devs.size / 2]
        val thresh = maxOf(80L, (mad * 2.5).roundToLong())
        val filtered = residuals.filter { abs(it.first - med) <= thresh }
        val totalW = filtered.sumOf { it.second }
        if (filtered.isEmpty() || totalW <= 0.0) return baseOffsetMs
        var acc = 0.0
        for ((r, w) in filtered) {
            acc += w
            if (acc >= totalW * 0.5) return baseOffsetMs + r
        }
        return baseOffsetMs + filtered.last().first
    }

    fun autoSyncAgainstReference(targetText: String, refText: String): Triple<Double, Long, String>? {
        val tCues = collectCueIntervalsMs(targetText)
        val rCues = collectCueIntervalsMs(refText)
        if (tCues.size < 8 || rCues.size < 8) return null
        val (rMerged, rTotal) = mergeIntervalsMs(rCues)
        if (rTotal < 4_000L) return null
        val rStarts = LongArray(rCues.size) { rCues[it].first }

        val scales = listOf(
            1.0 to "",
            (25.0 / 23.976) to "25→23.976fps",
            (23.976 / 25.0) to "23.976→25fps",
            (25.0 / 24.0) to "25→24fps",
            (24.0 / 25.0) to "24→25fps",
        )
        val maxShift = 360_000L
        val binMs = 100L
        val numBins = ((maxShift * 2L) / binMs).toInt() + 1

        var bestScore = 0.0
        var bestF1 = 0.0
        var bestScale = 1.0
        var bestLabel = ""
        var bestOffsetMs = 0L
        var bestScaleSecond = 0.0

        for ((scale, label) in scales) {
            val tScaled = tCues.map { (s, e) ->
                val ns = (s * scale).roundToLong()
                val ne = (e * scale).roundToLong().coerceAtLeast(ns + 100L)
                ns to ne
            }
            val bins = DoubleArray(numBins)
            var rLo = 0
            for ((ts, te) in tScaled) {
                val tm = (ts + te) / 2L
                while (rLo < rCues.size && rCues[rLo].first < ts - maxShift - 5_000L) rLo++
                var j = rLo
                while (j < rCues.size && rCues[j].first <= ts + maxShift + 5_000L) {
                    val (rs, re) = rCues[j]
                    val rm = (rs + re) / 2L
                    val d1 = rs - ts
                    if (d1 >= -maxShift && d1 <= maxShift) {
                        val idx1 = ((d1 + maxShift + 50L) / binMs).toInt()
                        if (idx1 >= 0 && idx1 < numBins) bins[idx1] += 2.0
                    }
                    val d2 = rm - tm
                    if (d2 >= -maxShift && d2 <= maxShift) {
                        val idx2 = ((d2 + maxShift + 50L) / binMs).toInt()
                        if (idx2 >= 0 && idx2 < numBins) bins[idx2] += 1.5
                    }
                    val d3 = re - te
                    if (d3 >= -maxShift && d3 <= maxShift) {
                        val idx3 = ((d3 + maxShift + 50L) / binMs).toInt()
                        if (idx3 >= 0 && idx3 < numBins) bins[idx3] += 1.0
                    }
                    j++
                }
            }

            val smooth = DoubleArray(numBins)
            for (i in 0 until numBins) {
                var v = bins[i]
                if (i >= 1) v += 0.75 * bins[i - 1]
                if (i + 1 < numBins) v += 0.75 * bins[i + 1]
                if (i >= 2) v += 0.25 * bins[i - 2]
                if (i + 2 < numBins) v += 0.25 * bins[i + 2]
                smooth[i] = v
            }

            val peaks = ArrayList<Pair<Long, Double>>()
            for (i in 1 until (numBins - 1)) {
                if (smooth[i] > 2.0 && smooth[i] >= smooth[i - 1] && smooth[i] >= smooth[i + 1]) {
                    peaks.add((i * binMs - maxShift) to smooth[i])
                }
            }
            peaks.sortByDescending { it.second }

            val candidates = ArrayList<Long>(7)
            for ((d, _) in peaks) {
                if (candidates.none { abs(it - d) < 1_200L }) {
                    candidates.add(d)
                    if (candidates.size >= 6) break
                }
            }
            if (abs(scale - 1.0) < 1e-6 && candidates.none { abs(it) < 1_200L }) {
                candidates.add(0L)
            }

            // Coarse-to-fine: 100ms sweep -> top 2 at 25ms -> winner at 10ms
            val coarseEvals = ArrayList<Triple<Long, Double, Double>>(candidates.size)
            for (cand in candidates) {
                var locSc = -1.0
                var locF1 = 0.0
                var locD = cand
                for (step in -3..3) {
                    val d = cand + step * 100L
                    val (sc, f1) = speechF1ScoreMs(rMerged, rTotal, rStarts, tScaled, d)
                    if (sc > locSc) { locSc = sc; locF1 = f1; locD = d }
                }
                coarseEvals.add(Triple(locD, locSc, locF1))
            }
            coarseEvals.sortByDescending { it.second }
            val evals = ArrayList<Triple<Long, Double, Double>>(coarseEvals.size)
            for ((idx, ce) in coarseEvals.withIndex()) {
                if (idx < 2) {
                    var locSc = ce.second
                    var locF1 = ce.third
                    var locD = ce.first
                    for (step in -3..3) {
                        val d = ce.first + step * 25L
                        val (sc, f1) = speechF1ScoreMs(rMerged, rTotal, rStarts, tScaled, d)
                        if (sc > locSc) { locSc = sc; locF1 = f1; locD = d }
                    }
                    evals.add(Triple(locD, locSc, locF1))
                } else {
                    evals.add(ce)
                }
            }
            evals.sortByDescending { it.second }
            if (evals.isNotEmpty()) {
                val best = evals[0]
                var locSc = best.second
                var locF1 = best.third
                var locD = best.first
                val medD = refineOffsetWeightedMedianMs(rStarts, tScaled, locD)
                val (medSc, medF1) = speechF1ScoreMs(rMerged, rTotal, rStarts, tScaled, medD)
                if (medSc >= locSc - 0.015) {
                    locD = medD
                    locSc = maxOf(locSc, medSc)
                    locF1 = medF1
                }
                val polishBase = locD
                for (step in -2..2) {
                    val d = polishBase + step * 10L
                    val (sc, f1) = speechF1ScoreMs(rMerged, rTotal, rStarts, tScaled, d)
                    if (sc > locSc) { locSc = sc; locF1 = f1; locD = d }
                }
                evals[0] = Triple(locD, locSc, locF1)
            }
            val top = evals.firstOrNull() ?: continue
            val runnerUp = evals.drop(1).firstOrNull { abs(it.first - top.first) >= 1_500L }?.second ?: 0.0
            if (top.second > bestScore) {
                bestScore = top.second
                bestF1 = top.third
                bestScale = scale
                bestLabel = label
                bestOffsetMs = top.first
                bestScaleSecond = runnerUp
            }
            if (abs(scale - 1.0) < 1e-6 && bestF1 >= 0.78 && bestScore >= 0.80) {
                val r1 = bestScore / maxOf(bestScaleSecond, 0.05)
                if (r1 >= 1.15) break
            }
        }

        val ratio = bestScore / maxOf(bestScaleSecond, 0.05)
        val strong = bestF1 >= 0.70 && bestScore >= 0.72 && ratio >= 1.03
        val normal = bestF1 >= 0.38 && bestScore >= 0.42 && ratio >= 1.15
        if (!strong && !normal) return null

        val scaleChanged = abs(bestScale - 1.0) > 0.005
        val offsetChanged = abs(bestOffsetMs) >= 80L
        if (!scaleChanged && !offsetChanged) return null

        val note = when {
            scaleChanged && offsetChanged -> "Auto-synced $bestLabel, ${"%+.1f".format(Locale.US, bestOffsetMs / 1000.0)}s"
            scaleChanged -> "Auto-synced $bestLabel"
            else -> "Auto-synced ${"%+.1f".format(Locale.US, bestOffsetMs / 1000.0)}s"
        }
        return Triple(bestScale, bestOffsetMs, note)
    }

    private fun applyScaleAndOffset(text: String, isVtt: Boolean, scale: Double, offsetMs: Long): String {
        return buildString(text.length + 64) {
            for (line in text.lines()) {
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
                        val ns = ((start * scale).roundToLong() + offsetMs).coerceAtLeast(0L)
                        val ne = ((end * scale).roundToLong() + offsetMs).coerceAtLeast(ns + 200L)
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
    }

    fun pickBestVerified(
        cacheDir: File,
        candidates: List<Subtitle>,
        releaseText: String?,
        videoId: String?,
        videoDurationMs: Long,
        videoFps: Double? = null,
        skipUrls: Set<String> = emptySet(),
        referenceUrl: String? = null,
        allSubsForConsensus: List<Subtitle> = emptyList(),
        originalLang: String? = null,
        titleName: String? = null,
    ): PickedSubtitle? {
        val rankedAll = rankCandidates(candidates, releaseText, videoId, videoFps, titleName)
        val filtered = rankedAll.filterNot { it.url in skipUrls }.ifEmpty { rankedAll }
        val outDir = File(cacheDir, "verified_subs").apply { mkdirs() }

        fun downloadBytes(u: String): ByteArray? = runCatching {
            if (u.startsWith("file://")) {
                File(Uri.parse(u).path ?: return@runCatching null).readBytes()
            } else {
                val conn = java.net.URL(u).openConnection() as java.net.HttpURLConnection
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
        }.getOrNull()

        var refTextCache: String? = null

        for (candidate in filtered.take(6)) {
            val (rawUrl, sencHint) = SubtitleDecoder.rawSubtitleUrl(candidate.url)
            val bytes = (if (rawUrl != candidate.url) downloadBytes(rawUrl) ?: downloadBytes(candidate.url) else downloadBytes(candidate.url)) ?: continue
            var verified = verifyAndPrepare(bytes, videoDurationMs, videoFps, candidate.fpsMilli, candidate.lang, sencHint).getOrNull() ?: continue
            if ((verified.ext == "srt" || verified.ext == "vtt") && verified.resyncNote == null &&
                !candidate.matchType.equals("h", true)
            ) {
                val effectiveRefUrl = referenceUrl?.takeIf { it.isNotBlank() && it != candidate.url }
                    ?: if (allSubsForConsensus.isNotEmpty()) {
                        pickConsensusReferenceCandidates(allSubsForConsensus, candidate.url, originalLang, releaseText, videoId, 1).firstOrNull()?.url
                    } else null
                if (!effectiveRefUrl.isNullOrBlank()) {
                    if (refTextCache == null) {
                        val (refRaw, refHint) = SubtitleDecoder.rawSubtitleUrl(effectiveRefUrl)
                        val refBytes = if (refRaw != effectiveRefUrl) downloadBytes(refRaw) ?: downloadBytes(effectiveRefUrl) else downloadBytes(effectiveRefUrl)
                        refTextCache = refBytes?.let {
                            val u = runCatching { SubtitleFiles.unpack(it) }.getOrDefault(it)
                            SubtitleDecoder.decode(u, null, refHint)
                        }
                    }
                    if (refTextCache != null) {
                        val synced = autoSyncAgainstReference(verified.content, refTextCache!!)
                        if (synced != null) {
                            val (scale, offsetMs, note) = synced
                            verified = verified.copy(
                                content = applyScaleAndOffset(verified.content, verified.ext == "vtt", scale, offsetMs),
                                resyncNote = note,
                            )
                        }
                    }
                }
            }
            val outFile = File(outDir, "sub2_${candidate.url.hashCode().toUInt()}.${verified.ext}")
            outFile.writeText(verified.content, Charsets.UTF_8)
            val localSub = candidate.copy(url = Uri.fromFile(outFile).toString())
            return PickedSubtitle(localSub, verified.cueCount, verified.resyncNote, candidate.url, verified.content)
        }
        return null
    }
}
