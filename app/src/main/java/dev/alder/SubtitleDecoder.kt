package dev.alder

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Turns the bytes of a subtitle file into clean UTF-8 text, whatever encoding it was saved as.
 * Order:
 *  1. UTF-16 LE/BE BOM
 *  2. BOM-less UTF-16 detection
 *  3. Strict UTF-8 (with BOM stripped if present) + double-encoded mojibake repair
 *  4. Mixed UTF-8 + legacy lines (credit line in another code page decoded on its own)
 *  5. Optional `?senc=` hint & language-hinted legacy code pages, scored by Unicode script
 */
internal object SubtitleDecoder {
    internal enum class Script {
        LATIN, CYRILLIC, HANGUL, HAN, HIRAGANA, KATAKANA, BOPOMOFO, ARABIC, HEBREW, GREEK, THAI, OTHER
    }

    private fun scriptOf(cp: Int): Script = when (cp) {
        in 0x0041..0x024F, in 0x1E00..0x1EFF, in 0x2C60..0x2C7F, in 0xA720..0xA7FF -> Script.LATIN
        in 0x0370..0x03FF, in 0x1F00..0x1FFF -> Script.GREEK
        in 0x0400..0x052F, in 0x2DE0..0x2DFF, in 0xA640..0xA69F -> Script.CYRILLIC
        in 0x0590..0x05FF, in 0xFB1D..0xFB4F -> Script.HEBREW
        in 0x0600..0x06FF, in 0x0750..0x077F, in 0x08A0..0x08FF, in 0xFB50..0xFDFF, in 0xFE70..0xFEFF -> Script.ARABIC
        in 0x0E00..0x0E7F -> Script.THAI
        in 0xAC00..0xD7AF, in 0x1100..0x11FF, in 0x3130..0x318F, in 0xA960..0xA97F, in 0xD7B0..0xD7FF -> Script.HANGUL
        in 0x3040..0x309F -> Script.HIRAGANA
        in 0x30A0..0x30FF, in 0x31F0..0x31FF, in 0xFF65..0xFF9F -> Script.KATAKANA
        in 0x3100..0x312F, in 0x31A0..0x31BF -> Script.BOPOMOFO
        in 0x4E00..0x9FFF, in 0x3400..0x4DBF, in 0xF900..0xFAFF, in 0x20000..0x2FA1F -> Script.HAN
        else -> Script.OTHER
    }

    internal class Profile(
        val scripts: Map<Script, Double>,
        val typical: String,
        val charsets: List<String>,
    )

    private const val ZH_TYPICAL = "的一是不了人我在有他这中大来上国个到说们为子和你地出道也时年得就那要下以生会自着去之过家学对可她里后小么心多" +
        "這來個說們時會著過學對裡後麼國為點開關"

    private val western = listOf("windows-1252", "ISO-8859-1", "ISO-8859-15")

    private fun latin(typical: String, vararg cs: String) =
        Profile(mapOf(Script.LATIN to 1.0), typical, cs.toList())

    /**
     * Extracts an optional `?senc=<hint>` query param and strips Stremio's `/subencoding-[^/]+/`
     * server-side transcoder segment (which corrupts legacy CP949/EUC-KR and other non-UTF-8 files
     * into U+FFFD) so we download untouched original bytes.
     */
    fun rawSubtitleUrl(url: String): Pair<String, String?> {
        var sencHint: String? = null
        val qIdx = url.indexOf('?')
        if (qIdx >= 0) {
            val hashIdx = url.indexOf('#', qIdx + 1).let { if (it >= 0) it else url.length }
            for (part in url.substring(qIdx + 1, hashIdx).split('&')) {
                val eq = part.indexOf('=')
                if (eq > 0 && part.substring(0, eq).equals("senc", ignoreCase = true)) {
                    val v = part.substring(eq + 1).trim().lowercase()
                    if (v.isNotEmpty()) {
                        sencHint = v
                        break
                    }
                }
            }
        }
        val stripped = Regex("/subencoding-[^/]+/").replace(url, "/")
        return stripped to sencHint
    }

    private fun mapCharsetLabel(label: String): String = when (label.trim().lowercase()) {
        "cp949", "ms949", "windows-949", "x-windows-949", "ks_c_5601-1987", "euc-kr" -> "x-windows-949"
        "cp1250" -> "windows-1250"
        "cp1251" -> "windows-1251"
        "cp1252" -> "windows-1252"
        "cp1253" -> "windows-1253"
        "cp1254" -> "windows-1254"
        "cp1255" -> "windows-1255"
        "cp1256" -> "windows-1256"
        "cp1257" -> "windows-1257"
        "cp1258" -> "windows-1258"
        "cp932", "ms932", "sjis", "shift_jis", "shift-jis" -> "windows-31j"
        "cp936", "ms936", "gb2312" -> "GBK"
        "cp950", "ms950" -> "Big5"
        "cp874", "tis-620" -> "x-windows-874"
        else -> label.trim()
    }

    private fun profileFor(lang: String?, traditional: Boolean): Profile? {
        val base = Languages.code(lang)?.let(Languages::base) ?: return null
        val cyr = Profile(
            mapOf(Script.CYRILLIC to 1.0),
            "оеаинтсрвлкмдпуяыьгзбчйхжшюцщэф",
            if (base == "uk") listOf("windows-1251", "KOI8-U", "KOI8-R", "ISO-8859-5", "IBM866")
            else listOf("windows-1251", "KOI8-R", "ISO-8859-5", "IBM866", "KOI8-U"),
        )
        return when (base) {
            "ko" -> Profile(
                mapOf(Script.HANGUL to 1.0, Script.HAN to 0.4),
                "이다는의에을를가고아니그하지요나도서어",
                listOf("x-windows-949", "windows-949", "EUC-KR"),
            )
            "ja" -> Profile(
                mapOf(
                    Script.HIRAGANA to 1.0,
                    Script.KATAKANA to 1.0,
                    Script.HAN to 1.0,
                ),
                "のにをはがでたてとしいうるこれまな",
                listOf("windows-31j", "Shift_JIS", "EUC-JP"),
            )
            "zh" -> Profile(
                mapOf(Script.HAN to 1.0, Script.BOPOMOFO to 1.0),
                ZH_TYPICAL,
                if (traditional) listOf("Big5", "x-MS950-HKSCS", "GBK", "GB18030")
                else listOf("GBK", "GB18030", "Big5"),
            )
            "ru", "bg", "sr", "mk", "be", "uk" -> cyr
            "ar", "fa", "ur" -> Profile(
                mapOf(Script.ARABIC to 1.0),
                "اليمنهوبرتسكدفقعحجصشخزضطغظذثءةىئؤ",
                listOf("windows-1256", "ISO-8859-6"),
            )
            "he", "yi" -> Profile(
                mapOf(Script.HEBREW to 1.0),
                "אבגדהוזחטיכלמנסעפצקרשת",
                listOf("windows-1255", "ISO-8859-8"),
            )
            "el" -> Profile(
                mapOf(Script.GREEK to 1.0),
                "αεοιτνρσκμπυλδηγωθχφβξζψ",
                listOf("windows-1253", "ISO-8859-7"),
            )
            "tr", "az" -> latin("ğışİçöüĞŞÇÖÜ", "windows-1254", "ISO-8859-9")
            "pl" -> latin("ąćęłńóśźżĄĆĘŁŃÓŚŹŻ", "windows-1250", "ISO-8859-2")
            "cs", "sk" -> latin("ěščřžýáíéúůďťňčľĺŕ", "windows-1250", "ISO-8859-2")
            "hu" -> latin("őűéáíóöüú", "windows-1250", "ISO-8859-2")
            "ro" -> latin("ăâîșțşţ", "windows-1250", "ISO-8859-2")
            "hr", "sl", "bs", "sq" -> latin("čćžšđ", "windows-1250", "ISO-8859-2")
            "th" -> Profile(
                mapOf(Script.THAI to 1.0),
                "กขคงจดตนบปมยรลวสหอะาิีึืุูเแโใไ",
                listOf("x-windows-874", "windows-874", "TIS-620", "ISO-8859-11"),
            )
            "vi" -> latin("ăâđêôơưạảấầẩẫậắằẳẵặẹẻẽếềểễệ", "windows-1258")
            "lt", "lv", "et" -> latin("ąčęėįšųūžāēģīķļņ", "windows-1257", "ISO-8859-13", "ISO-8859-4")
            else -> latin("éèêàâçùûôîïäöüßñáíóúãõ", *western.toTypedArray())
        }
    }

    private val fallbacks = listOf(
        "windows-1252", "x-windows-949", "windows-31j", "GBK", "Big5", "windows-1251", "KOI8-R",
        "windows-1256", "windows-1255", "windows-1253", "windows-1254", "windows-1250",
        "x-windows-874", "windows-1258", "windows-1257", "EUC-JP", "GB18030",
        "ISO-8859-15", "ISO-8859-2", "ISO-8859-7",
    )

    private fun charset(name: String): Charset? = runCatching { Charset.forName(name) }.getOrNull()

    fun decode(bytes: ByteArray, lang: String? = null, sencHint: String? = null): String {
        if (bytes.isEmpty()) return ""
        val n = bytes.size
        fun b(i: Int) = bytes[i].toInt() and 0xFF
        if (n >= 2 && b(0) == 0xFF && b(1) == 0xFE) return String(bytes, 2, n - 2, Charsets.UTF_16LE).removePrefix("\uFEFF")
        if (n >= 2 && b(0) == 0xFE && b(1) == 0xFF) return String(bytes, 2, n - 2, Charsets.UTF_16BE).removePrefix("\uFEFF")
        val bom8 = n >= 3 && b(0) == 0xEF && b(1) == 0xBB && b(2) == 0xBF
        val body = if (bom8) bytes.copyOfRange(3, n) else bytes
        bomlessUtf16(body)?.let { return it.removePrefix("\uFEFF") }
        val traditional = lang?.lowercase()?.let { l -> listOf("tw", "hk", "hant", "zht", "cht", "big5").any { it in l } } == true
        val profile = profileFor(lang, traditional)
        strictUtf8(body)?.let { utf8 ->
            return maybeRepairMojibake(utf8, profile).removePrefix("\uFEFF")
        }
        decodeMixed(body, profile, sencHint)?.let { return it.removePrefix("\uFEFF") }
        return chooseLegacy(body, profile, sencHint).second.removePrefix("\uFEFF")
    }

    fun looksCorrupted(text: String, lang: String? = null): Boolean {
        var nonAscii = 0
        var fffd = 0
        var letterNonAscii = 0
        var expectedHits = 0
        val traditional = lang?.lowercase()?.let { l -> listOf("tw", "hk", "hant", "zht", "cht", "big5").any { it in l } } == true
        val profile = profileFor(lang, traditional)
        val checkNonLatin = profile?.scripts?.keys?.any { it != Script.LATIN } == true

        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (cp < 0x80) continue
            nonAscii++
            if (cp == 0xFFFD) {
                fffd++
                continue
            }
            if (Character.isLetter(cp)) {
                letterNonAscii++
                if (profile != null && scriptOf(cp) in profile.scripts.keys) {
                    expectedHits++
                }
            }
        }
        if (fffd >= 2 || (nonAscii > 0 && fffd.toDouble() / nonAscii >= 0.01)) return true
        if (checkNonLatin && letterNonAscii >= 20 && expectedHits.toDouble() / letterNonAscii < 0.20) return true
        return false
    }

    private fun cp1252CharToByte(ch: Char): Int? {
        val cp = ch.code
        if (cp <= 0xFF) return cp
        return when (ch) {
            '€' -> 0x80; '‚' -> 0x82; 'ƒ' -> 0x83; '„' -> 0x84; '…' -> 0x85; '†' -> 0x86; '‡' -> 0x87
            'ˆ' -> 0x88; '‰' -> 0x89; 'Š' -> 0x8A; '‹' -> 0x8B; 'Œ' -> 0x8C; 'Ž' -> 0x8E
            '‘' -> 0x91; '’' -> 0x92; '“' -> 0x93; '”' -> 0x94; '•' -> 0x95; '–' -> 0x96; '—' -> 0x97
            '˜' -> 0x98; '™' -> 0x99; 'š' -> 0x9A; '›' -> 0x9B; 'œ' -> 0x9C; 'ž' -> 0x9E; 'Ÿ' -> 0x9F
            else -> null
        }
    }

    private fun maybeRepairMojibake(text: String, profile: Profile?): String {
        if (text.none { it.code >= 0x80 }) return text
        val raw = ByteArray(text.length)
        for (i in text.indices) {
            val b = cp1252CharToByte(text[i]) ?: return text
            raw[i] = b.toByte()
        }
        val origScore = scoreDetailed(text, profile).score
        strictUtf8(raw)?.let { reUtf8 ->
            if ('\uFFFD' !in reUtf8 && scoreDetailed(reUtf8, profile).score > origScore + 5.0) {
                return reUtf8
            }
        }
        if (profile != null && profile.scripts.keys.any { it != Script.LATIN }) {
            val cs = profile.charsets.firstNotNullOfOrNull { charset(it) }
            if (cs != null) {
                val reLeg = lenient(raw, cs)
                if ('\uFFFD' !in reLeg && scoreDetailed(reLeg, profile).score > origScore + 10.0) {
                    return reLeg
                }
            }
        }
        return text
    }

    private fun bomlessUtf16(bytes: ByteArray): String? {
        val n = minOf(bytes.size, 400) and 1.inv()
        if (n < 8) return null
        var even = 0
        var odd = 0
        for (i in 0 until n) if (bytes[i].toInt() == 0) { if (i % 2 == 0) even++ else odd++ }
        val half = n / 2
        return when {
            odd >= half * 0.3 && even == 0 -> String(bytes, Charsets.UTF_16LE)
            even >= half * 0.3 && odd == 0 -> String(bytes, Charsets.UTF_16BE)
            else -> null
        }
    }

    internal fun strictUtf8(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) { null }

    private fun lenient(bytes: ByteArray, cs: Charset): String =
        cs.newDecoder().onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE)
            .decode(ByteBuffer.wrap(bytes)).toString()

    private fun decodeMixed(bytes: ByteArray, profile: Profile?, sencHint: String?): String? {
        val starts = ArrayList<Int>()
        var s = 0
        for (i in bytes.indices) if (bytes[i] == '\n'.code.toByte()) { starts.add(s); s = i + 1 }
        if (s < bytes.size) starts.add(s)
        starts.add(bytes.size)
        val lines = starts.size - 1
        val ok = arrayOfNulls<String>(lines)
        var good = 0
        var bad = 0
        val badBytes = ByteArrayOutputStream()
        for (k in 0 until lines) {
            val slice = bytes.copyOfRange(starts[k], if (k == lines - 1) bytes.size else starts[k + 1])
            val t = strictUtf8(slice)
            if (t != null) { ok[k] = t; if (slice.any { it < 0 }) good++ } else { bad++; badBytes.write(slice) }
        }
        if (bad == 0 || good < 2 * bad) return null
        val cs = chooseLegacy(badBytes.toByteArray(), profile, sencHint).first
        val out = StringBuilder(bytes.size)
        for (k in 0 until lines) out.append(ok[k] ?: lenient(bytes.copyOfRange(starts[k], if (k == lines - 1) bytes.size else starts[k + 1]), cs))
        return out.toString()
    }

    private fun chooseLegacy(bytes: ByteArray, profile: Profile?, sencHint: String?): Pair<Charset, String> {
        val tried = HashSet<String>()
        fun best(names: List<String>): Triple<Charset, String, ScoreResult>? {
            var top: Triple<Charset, String, ScoreResult>? = null
            for (name in names) {
                val cs = charset(name) ?: continue
                if (!tried.add(cs.name())) continue
                val text = lenient(bytes, cs)
                val sr = scoreDetailed(text, profile)
                if (top == null || sr.score > top.third.score) top = Triple(cs, text, sr)
            }
            return top
        }
        val hintList = if (!sencHint.isNullOrBlank()) listOf(mapCharsetLabel(sencHint)) else emptyList()
        if (hintList.isNotEmpty()) {
            val h = best(hintList)
            if (h != null && h.third.score >= 0.0 && cleanRatio(h.second, h.third)) return h.first to h.second
        }
        val hinted = profile?.charsets ?: emptyList()
        val first = if (hinted.isNotEmpty()) best(hinted) else null
        if (first != null && first.third.score >= 0.0 && cleanRatio(first.second, first.third)) return first.first to first.second
        val rest = best(if (profile == null) fallbacks else western + fallbacks)
        val winner = listOfNotNull(first, rest).maxByOrNull { it.third.score }
            ?: return Charsets.ISO_8859_1 to String(bytes, Charsets.ISO_8859_1)
        return winner.first to winner.second
    }

    private fun cleanRatio(text: String, sr: ScoreResult): Boolean {
        if ('\uFFFD' in text) return false
        val allowed = maxOf(2, kotlin.math.ceil(sr.nonAscii * 0.02).toInt())
        return sr.badChars <= allowed
    }

    private val weirdSymbols = "¤¦¸"
    private val okSymbols = "♪♫€£¥©®°™±×÷§¶•·–—‘’“”„…«»¿¡¢½¼¾²³¹ªº"

    private data class ScoreResult(val score: Double, val nonAscii: Int, val badChars: Int)

    internal fun score(text: String, profile: Profile?): Double = scoreDetailed(text, profile).score

    private fun scoreDetailed(text: String, profile: Profile?): ScoreResult {
        var sc = 0.0
        var nonAscii = 0
        var badChars = 0
        val counts = IntArray(Script.entries.size)
        var typicalHits = 0
        var i = 0
        val typical = profile?.typical.orEmpty()
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (cp < 0x80) continue
            nonAscii++
            when {
                cp == 0xFFFD -> { sc -= 50.0; badChars++ }
                cp in 0x80..0x9F -> { sc -= 30.0; badChars++ }
                cp in 0xFF61..0xFF9F -> { sc -= 2.0; badChars++ }
                Character.getType(cp).let {
                    it == Character.PRIVATE_USE.toInt() || it == Character.UNASSIGNED.toInt() || it == Character.SURROGATE.toInt()
                } -> { sc -= 20.0; badChars++ }
                Character.isLetter(cp) -> {
                    val script = scriptOf(cp)
                    counts[script.ordinal]++
                    if (typical.isNotEmpty() && cp < 0x10000 && typical.indexOf(cp.toChar()) >= 0) typicalHits++
                }
                cp < 0x10000 && weirdSymbols.indexOf(cp.toChar()) >= 0 -> { sc -= 2.0; badChars++ }
                cp < 0x10000 && okSymbols.indexOf(cp.toChar()) >= 0 -> Unit
                Character.getType(cp).let {
                    it == Character.OTHER_SYMBOL.toInt() || it == Character.MODIFIER_SYMBOL.toInt()
                } -> if (cp != 0x266A && cp != 0x266B) { sc -= 1.5; badChars++ }
            }
        }
        val total = counts.sum()
        if (total > 0) {
            if (profile != null) {
                for (script in Script.entries) {
                    val c = counts[script.ordinal]
                    if (c == 0) continue
                    val w = profile.scripts[script]
                    if (w != null) sc += c * w else { sc -= 4.0 * c; badChars += c }
                }
                sc += 0.5 * typicalHits
            } else {
                val dominant = counts.indices.maxByOrNull { counts[it] } ?: 0
                val domScript = Script.entries[dominant]
                val multiByte = domScript in setOf(
                    Script.HANGUL,
                    Script.HAN,
                    Script.HIRAGANA,
                    Script.KATAKANA,
                )
                for (k in counts.indices) {
                    if (k == dominant) sc += counts[k].toDouble() * (if (multiByte) 2.2 else 1.0)
                    else { sc -= 4.0 * counts[k]; badChars += counts[k] }
                }
                if (domScript == Script.CYRILLIC) {
                    val rareCyr = "ѕЅіІїЇєЄґҐјЈљњћђџ"
                    for (ch in text) if (ch in rareCyr) sc -= 3.0
                }
                var prevNonAsciiLower = false
                for (ch in text) {
                    if (ch.code >= 0x80 && Character.isLetter(ch)) {
                        if (prevNonAsciiLower && Character.isUpperCase(ch)) sc -= 3.0
                        prevNonAsciiLower = Character.isLowerCase(ch)
                    } else {
                        prevNonAsciiLower = false
                    }
                }
            }
        }
        return ScoreResult(sc, nonAscii, badChars)
    }
}
