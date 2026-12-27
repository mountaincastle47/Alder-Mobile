package dev.alder

import android.content.Context
import android.content.SharedPreferences
import android.app.ActivityManager
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import dev.alder.ui.setupEdgeToEdgeDark
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

/**
 * Choices kept on this TV. Most are shared by every profile (they're about the TV and the sound system); taste (release
 * type, dubs and audio language) is kept per profile under "key@profileId".
 */
object Settings {
    private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    /** The language Alder shows ("es", "pt-BR", "ko"), for the whole app; empty follows the system language. */
    fun appLanguage(c: Context): String {
        val locales = androidx.appcompat.app.AppCompatDelegate.getApplicationLocales()
        if (!locales.isEmpty) return locales[0]?.toLanguageTag().orEmpty()
        return prefs(c).getString("appLanguage", "").orEmpty()
    }

    fun setAppLanguage(c: Context, tag: String) {
        prefs(c).edit().putString("appLanguage", tag).apply()
        val list = if (tag.isEmpty()) androidx.core.os.LocaleListCompat.getEmptyLocaleList()
        else androidx.core.os.LocaleListCompat.forLanguageTags(tag)
        androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(list)
    }
    /** Optional BCP-47 metadata language override for TMDB titles, overviews, and cast; empty follows app language. */
    fun metadataLanguage(c: Context): String = prefs(c).getString("metadataLanguage", "").orEmpty()
    fun setMetadataLanguage(c: Context, tag: String) {
        val clean = tag.trim()
        prefs(c).edit().putString("metadataLanguage", clean).apply()
        Tmdb.setMetadataLanguage(clean)
    }
    fun maxHeight(c: Context) = prefs(c).getInt("maxHeight", 0) // 0: no limit
    fun displayHeight(c: Context) = prefs(c).getInt("displayHeight", 0) // 0: auto
    fun maxSizeGb(c: Context) = prefs(c).getInt("maxSizeGb", 0) // 0: no limit
    /** "": as the addon orders them, "dv" or "hdr10": that first, "off": plain releases only. */
    fun hdrPref(c: Context): String {
        val p = prefs(c)
        if (!p.contains("hdrPref")) p.edit().putString("hdrPref", if (p.getBoolean("hdr", true)) "" else "off").remove("hdr").apply() // was On/Off
        return p.getString("hdrPref", "").orEmpty()
    }
    fun hdr(c: Context) = hdrPref(c) != "off"
    /** "": no preference, "remux", "encode" (smaller BluRay and web encodes) or "web". */
    fun release(c: Context) = prefs(c).getString(profileKey(c, "release"), "").orEmpty()
    /** "": no preference, "original": dubs last, "mine": the audio language first. */
    fun dub(c: Context) = prefs(c).getString(profileKey(c, "dub"), "").orEmpty()
    fun profileKey(c: Context, key: String) = "$key@${Profiles.active(c)?.id}"
    /**
     * Titles this profile hid from Continue Watching on this TV: id to {name, timeOffset}, so Settings can put them
     * back. ponytail: this TV only; titles hidden in Stremio elsewhere aren't listed.
     */
    fun hidden(c: Context) = runCatching { org.json.JSONObject(prefs(c).getString(profileKey(c, "hidden"), null)!!) }
        .getOrDefault(org.json.JSONObject())
    fun setHidden(c: Context, all: org.json.JSONObject) = prefs(c).edit().putString(profileKey(c, "hidden"), all.toString()).apply()
    fun blurThumbnails(c: Context) = prefs(c).getBoolean(profileKey(c, "blurThumbnails"), prefs(c).getBoolean("blurThumbnails", false))
    fun hiddenRows(c: Context): Set<String> = prefs(c).getStringSet(profileKey(c, "hiddenRows"), emptySet()) ?: emptySet()
    fun hideRow(c: Context, rowTitle: String) {
        val current = hiddenRows(c).toMutableSet()
        current.add(rowTitle)
        prefs(c).edit().putStringSet(profileKey(c, "hiddenRows"), current).apply()
    }
    fun unhideRow(c: Context, rowTitle: String) {
        val current = hiddenRows(c).toMutableSet()
        current.remove(rowTitle)
        prefs(c).edit().putStringSet(profileKey(c, "hiddenRows"), current).apply()
    }
    fun startTab(c: Context) = prefs(c).getString(profileKey(c, "startTab"), "home").orEmpty()
    /** Whether a tab after Home shows in the top bar, by its id in [tabsFor]; hiding an add-on's tab keeps the add-on. */
    fun tabShown(c: Context, id: String) = prefs(c).getBoolean(profileKey(c, tabKey(id)), true)
    fun setTabShown(c: Context, id: String, shown: Boolean) = prefs(c).edit().putBoolean(profileKey(c, tabKey(id)), shown).apply()
    // Movies, Shows and Live keep the keys of the switches they had before Settings › Tabs, so those choices carry over.
    private fun tabKey(id: String) = when (id) {
        "movies" -> "showMovies"
        "shows" -> "showShows"
        "live" -> "showLive"
        "library" -> "showLibrary"
        else -> "showTab:" + id.removePrefix("type:")
    }
    /** The tabs after Home in this profile's order ([orderTabs] fills in the ones it never placed). */
    fun tabOrder(c: Context): List<String> =
        runCatching { org.json.JSONArray(prefs(c).getString(profileKey(c, "tabOrder"), "[]")).strings() }.getOrDefault(emptyList())
    fun setTabOrder(c: Context, ids: List<String>) = prefs(c).edit().putString(profileKey(c, "tabOrder"), org.json.JSONArray(ids).toString()).apply()
    fun featuredHome(c: Context) = prefs(c).getBoolean(profileKey(c, "featuredHome"), false)
    fun heroEnabled(c: Context) = prefs(c).getBoolean(profileKey(c, "heroEnabled"), true)
    fun setHeroEnabled(c: Context, on: Boolean) = prefs(c).edit().putBoolean(profileKey(c, "heroEnabled"), on).apply()
    fun oledMode(c: Context) = prefs(c).getBoolean("oledMode", false)
    fun setOledMode(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("oledMode", on).apply()
        dev.alder.ui.AlderColors.oledEnabled = on
    }
    fun disableP2P(c: Context) = prefs(c).getBoolean("disableP2P", false)
    fun setDisableP2P(c: Context, on: Boolean) = prefs(c).edit().putBoolean("disableP2P", on).apply()
    fun streamSortOrder(c: Context) = prefs(c).getString("streamSortOrder", "quality_size") ?: "quality_size"
    fun setStreamSortOrder(c: Context, value: String) = prefs(c).edit().putString("streamSortOrder", value).apply()
    fun autoSkipIntro(c: Context) = prefs(c).getBoolean("autoSkipIntro", false)
    fun setAutoSkipIntro(c: Context, on: Boolean) = prefs(c).edit().putBoolean("autoSkipIntro", on).apply()
    fun autoSkipBinge(c: Context) = prefs(c).getBoolean("autoSkipBinge", true)
    fun setAutoSkipBinge(c: Context, on: Boolean) = prefs(c).edit().putBoolean("autoSkipBinge", on).apply()
    fun autoSkipMode(c: Context) = prefs(c).getString("autoSkipMode", "verified_only") ?: "verified_only"
    fun setAutoSkipMode(c: Context, value: String) = prefs(c).edit().putString("autoSkipMode", value).apply()

    fun shouldAutoSkipIntro(
        alwaysSkip: Boolean,
        bingeSkip: Boolean,
        isBinge: Boolean,
        mode: String,
        hasVerifiedIntro: Boolean,
    ): String {
        val active = alwaysSkip || (bingeSkip && isBinge)
        if (!active) return "none"
        if (hasVerifiedIntro) return "verified"
        return if (mode == "verified_and_auto") "auto" else "none"
    }

    fun autoSkipOutro(c: Context) = prefs(c).getBoolean("autoSkipOutro", false)
    fun setAutoSkipOutro(c: Context, on: Boolean) = prefs(c).edit().putBoolean("autoSkipOutro", on).apply()
    fun autoSkipOutroBinge(c: Context) = prefs(c).getBoolean("autoSkipOutroBinge", true)
    fun setAutoSkipOutroBinge(c: Context, on: Boolean) = prefs(c).edit().putBoolean("autoSkipOutroBinge", on).apply()
    fun autoSkipOutroMode(c: Context) = prefs(c).getString("autoSkipOutroMode", "verified_only") ?: "verified_only"
    fun setAutoSkipOutroMode(c: Context, value: String) = prefs(c).edit().putString("autoSkipOutroMode", value).apply()

    fun autoSwitchOnBuffer(c: Context): Boolean = prefs(c).getBoolean("autoSwitchOnBuffer", true)
    fun setAutoSwitchOnBuffer(c: Context, value: Boolean) = prefs(c).edit().putBoolean("autoSwitchOnBuffer", value).apply()

    fun titleSubLang(c: Context, metaId: String): String? =
        prefs(c).getString(profileKey(c, "titleSubLang_$metaId"), null)?.ifBlank { null }

    fun setTitleSubLang(c: Context, metaId: String, langCode: String?) {
        val k = profileKey(c, "titleSubLang_$metaId")
        val ed = prefs(c).edit()
        if (langCode.isNullOrBlank()) ed.remove(k) else ed.putString(k, langCode)
        ed.apply()
    }

    fun autoOutroWindowMs(durationMs: Long): Long =
        (durationMs * 0.04).toLong().coerceIn(30_000L, 90_000L)

    fun shouldAutoSkipOutro(
        alwaysSkip: Boolean,
        bingeSkip: Boolean,
        isBinge: Boolean,
        mode: String,
        hasVerifiedOutro: Boolean,
        hasNextEpisode: Boolean,
    ): String {
        if (!hasNextEpisode) return "none"
        val active = alwaysSkip || (bingeSkip && isBinge)
        if (!active) return "none"
        if (hasVerifiedOutro) return "verified"
        return if (mode == "verified_and_auto") "auto" else "none"
    }
    fun subtitlePosition(c: Context) = prefs(c).getInt("subPos", 12).coerceIn(0, 80)
    fun setSubtitlePosition(c: Context, pct: Int) = prefs(c).edit().putInt("subPos", pct.coerceIn(0, 80)).apply()
    /** "imdb", "letterboxd", "both", or "off"; Letterboxd needs [mdblistKey] and covers films only. */
    fun ratings(c: Context) = prefs(c).getString("ratings", "imdb").orEmpty().ifEmpty { "imdb" }
    fun posterRatings(c: Context) = prefs(c).getBoolean("posterRatings", true)
    fun setPosterRatings(c: Context, on: Boolean) = prefs(c).edit().putBoolean("posterRatings", on).apply()
    fun rpdbKey(c: Context) = prefs(c).getString("rpdbKey", "").orEmpty()
    fun setRpdbKey(c: Context, key: String) = prefs(c).edit().putString("rpdbKey", key.trim()).apply()
    fun showPosterRatings(c: Context) = ratings(c) != "off" && posterRatings(c)
    /** Series badge rule for [Library.newEpisodeCount]: "aired", "season" or "off". */
    fun episodeBadges(c: Context) = prefs(c).getString("episodeBadges", "aired").orEmpty().ifEmpty { "aired" }
    fun mdblistKey(c: Context) = prefs(c).getString("mdblistKey", "").orEmpty()
    fun setMdblistKey(c: Context, key: String) = prefs(c).edit().putString("mdblistKey", key.trim()).apply()
    /** Letterboxd is asked for only when it can show: a film, a key, and a pick that includes it. */
    fun wantsLetterboxd(c: Context, type: String, id: String) =
        type == "movie" && id.startsWith("tt") && ratings(c) !in setOf("imdb", "off") && mdblistKey(c).isNotEmpty()
    /** A removed profile's taste goes with it, so a new profile in its place starts with none. */
    fun forget(c: Context, profileId: String) = forgetPrefs(prefs(c), profileId)

    internal fun forgetPrefs(prefs: SharedPreferences, profileId: String) = prefs.edit().apply {
        listOf(
            "release", "dub", "audioLang", "audioFallback", "subLang", "subPref", "hidden", "blurThumbnails",
            "hiddenRows", "startTab", "showMovies", "showShows", "showLive", "showLibrary",
            "tabOrder", "featuredHome", "heroEnabled", "recentSubLangs", "recentAudioLangs",
        ).forEach { remove("$it@$profileId") }
        prefs.all.keys.filter { (it.startsWith("title:") || it.startsWith("showTab:")) && it.endsWith("@$profileId") }.forEach(::remove)
    }.apply()

    /**
     * What the viewer picked in the player's Audio & subtitles and speed for one title (a series' episodes share it), so the next
     * episode and a resume start the same way. Language codes; subtitles "" is Off; null where nothing was picked.
     * [subtitle]: the exact subtitle picked for video [subtitleVideo] ("addon:<url>" or "file:<track id>"), as Stremio
     * keeps it per video. [speed] is the playback speed, 1 when never changed.
     */
    class TitleChoice(val audio: String?, val subtitles: String?, val subtitleVideo: String? = null, val subtitle: String? = null, val speed: Float = 1f)

    fun titleChoice(c: Context, metaId: String): TitleChoice? = prefs(c).getString(profileKey(c, "title:$metaId"), null)
        ?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
        ?.let { TitleChoice(it.text("audio"), if (it.has("subtitles")) it.optString("subtitles") else null,
            it.text("subtitleVideo"), it.text("subtitle"), it.optDouble("speed", 1.0).toFloat()) }

    fun pickedInPlayer(c: Context, metaId: String, audio: String? = null, subtitles: String? = null,
                       video: String? = null, subtitle: String? = null, speed: Float? = null) {
        val key = profileKey(c, "title:$metaId")
        val json = prefs(c).getString(key, null)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() } ?: org.json.JSONObject()
        audio?.let { json.put("audio", it) }
        subtitles?.let { json.put("subtitles", it) }
        speed?.let { json.put("speed", it.toDouble()) }
        video?.let { json.put("subtitleVideo", it).put("subtitle", subtitle.orEmpty()) }
        prefs(c).edit().putString(key, json.toString()).apply()
    }
    fun alwaysList(c: Context) = prefs(c).getBoolean("alwaysList", false)
    /** Settings › Source list: true shows each source as its add-on wrote it, in a wider list. */
    fun addonText(c: Context) = prefs(c).getBoolean("addonText", false)
    fun matchFrameRate(c: Context) = prefs(c).getBoolean("matchFrameRate", true)
    fun decodeAudio(c: Context) = prefs(c).getBoolean("decodeAudio", false)
    val UI_SCALE_STEPS = listOf(75, 85, 100, 125, 150, 175, 200, 225)
    fun normalizeUiScale(pct: Int): Int = pct.coerceIn(75, 225)
    fun uiScalePercent(c: Context): Int = normalizeUiScale(prefs(c).getInt("uiScale", 100))
    fun setUiScalePercent(c: Context, pct: Int) {
        val normalized = normalizeUiScale(pct)
        prefs(c).edit().putInt("uiScale", normalized).apply()
        dev.alder.ui.AlderColors.uiScalePercent = normalized
    }
    /** Settings › UI Scale, for this device: 1.0 (100%) is the default size. */
    fun uiScale(c: Context) = uiScalePercent(c) / 100f
    /** Settings › Video player: null plays in Alder, else the package of the video app each source goes to. */
    fun externalPlayer(c: Context) = prefs(c).getString("videoPlayer", "").orEmpty().ifEmpty { null }
    fun clearDialogue(c: Context) = prefs(c).getBoolean("clearDialogue", false)
    fun setClearDialogue(c: Context, on: Boolean) = prefs(c).edit().putBoolean("clearDialogue", on).apply()
    /** "on", "foreign" (only when audio differs or forced), "off". Migrates old Boolean "subtitles". */
    fun subPref(c: Context): String {
        val p = prefs(c)
        val key = profileKey(c, "subPref")
        val oldKey = "subtitles"
        if (!p.contains(key)) {
            val fallback = if (p.contains(oldKey)) {
                val oldBool = runCatching { p.getBoolean(oldKey, true) }.getOrDefault(true)
                if (oldBool) "on" else "off"
            } else "on"
            p.edit().putString(key, fallback).remove(oldKey).apply()
        }
        return p.getString(key, "on").orEmpty().ifEmpty { "on" }
    }
    fun subtitles(c: Context) = subPref(c) != "off"
    /** Two-letter code of the dub to start with: the TV's language unless one is picked. */
    fun audioLanguage(c: Context): String = prefs(c).getString(profileKey(c, "audioLang"), prefs(c).getString("audioLang", ""))
        .orEmpty().ifEmpty { Languages.code(Locale.getDefault().toLanguageTag()) ?: "en" }
    fun preferredAudio(c: Context, metaId: String?): String = metaId?.let { titleChoice(c, it)?.audio } ?: audioLanguage(c)
    fun fallbackAudio(c: Context): String = prefs(c).getString(profileKey(c, "audioFallback"), "en").orEmpty()
    /** Ordered list of preferred subtitle language codes for this profile (defaults to device language). */
    fun subtitleLanguages(c: Context): List<String> {
        val raw = prefs(c).getString(profileKey(c, "subLang"), "").orEmpty()
        val parsed = raw.split(',', ';')
            .mapNotNull { token -> token.trim().takeIf { it.isNotEmpty() }?.let { Languages.code(it) } }
            .distinct()
        return parsed.ifEmpty { listOf(Languages.code(Locale.getDefault().toLanguageTag()) ?: "en") }
    }
    fun subtitleLanguagesCsv(c: Context): String = subtitleLanguages(c).joinToString(",")
    fun setSubtitleLanguages(c: Context, codes: List<String>) {
        val cleaned = codes.mapNotNull { Languages.code(it) }.distinct()
            .ifEmpty { listOf(Languages.code(Locale.getDefault().toLanguageTag()) ?: "en") }
        prefs(c).edit().putString(profileKey(c, "subLang"), cleaned.joinToString(",")).apply()
    }
    /** Primary preferred subtitle language code (first entry in [subtitleLanguages]). */
    fun subtitleLanguage(c: Context): String = subtitleLanguages(c).first()
    fun subtitleSize(c: Context) = prefs(c).getInt("subSize", 100) // percent of Media3's default size
    fun subtitleColorName(c: Context): String = prefs(c).getString("subColor", "white").orEmpty().ifEmpty { "white" }
    fun subtitleColor(c: Context) = subtitleColorValue(subtitleColorName(c))
    /** The player's picture: "fit" (whole picture, bars), "zoom" (fills the screen, crops) or "stretch". */
    fun pictureFit(c: Context) = prefs(c).getString("pictureFit", "fit").orEmpty().ifEmpty { "fit" }
    fun setPictureFit(c: Context, fit: String) = prefs(c).edit().putString("pictureFit", fit).apply()
    fun subtitleBackground(c: Context) = prefs(c).getBoolean("subBackground", true)
    fun setSubtitleSize(c: Context, size: Int) = prefs(c).edit().putInt("subSize", size).apply()
    fun setSubtitleColor(c: Context, color: String) = prefs(c).edit().putString("subColor", color).apply()
    fun setSubtitleBackground(c: Context, on: Boolean) = prefs(c).edit().putBoolean("subBackground", on).apply()

    fun recentSubtitles(c: Context): List<String> = runCatching {
        val raw = prefs(c).getString(profileKey(c, "recentSubLangs"), null) ?: return emptyList()
        val arr = org.json.JSONArray(raw)
        (0 until arr.length()).map { arr.getString(it) }
    }.getOrDefault(emptyList())

    fun addRecentSubtitle(c: Context, langCode: String) {
        val updated = updateRecentLanguages(recentSubtitles(c), langCode, 3)
        prefs(c).edit().putString(profileKey(c, "recentSubLangs"), org.json.JSONArray(updated).toString()).apply()
    }

    fun recentAudio(c: Context): List<String> = runCatching {
        val raw = prefs(c).getString(profileKey(c, "recentAudioLangs"), null) ?: return emptyList()
        val arr = org.json.JSONArray(raw)
        (0 until arr.length()).map { arr.getString(it) }
    }.getOrDefault(emptyList())

    fun addRecentAudio(c: Context, langCode: String) {
        val updated = updateRecentLanguages(recentAudio(c), langCode, 3)
        prefs(c).edit().putString(profileKey(c, "recentAudioLangs"), org.json.JSONArray(updated).toString()).apply()
    }
}

/** ARGB color for subtitle text from a preference name. */
fun subtitleColorValue(name: String): Int = when (name.trim().lowercase()) {
    "gray" -> 0xFFBFBFBF.toInt()
    "yellow" -> 0xFFFFE600.toInt()
    "cyan" -> 0xFF00FFFF.toInt()
    "cream" -> 0xFFFFF5C0.toInt()
    "warm_white", "warm white", "warmwhite" -> 0xFFF3EEE6.toInt()
    else -> 0xFFFFFFFF.toInt()
}

/**
 * Every source writes languages its own way: the TV "es", a file's track "spa" or "es-MX", OpenSubtitles "spa", "ger"
 * or "pob", some add-ons "Spanish". [code] turns any of them into one code, so all comparisons go through it: two
 * letters, except Brazilian Portuguese ("pt-BR"), which OpenSubtitles keeps apart from Portugal's.
 */
object Languages {
    const val BRAZIL = "pt-BR"
    // ISO 639-2/B codes (OpenSubtitles sends these) where they differ from 639-2/T, OpenSubtitles' own, and Java's old ones.
    private val aliases = mapOf("alb" to "sq", "arm" to "hy", "baq" to "eu", "bur" to "my", "chi" to "zh", "cze" to "cs",
        "dut" to "nl", "fre" to "fr", "geo" to "ka", "ger" to "de", "gre" to "el", "ice" to "is", "mac" to "mk", "mao" to "mi",
        "may" to "ms", "per" to "fa", "spl" to "es", "rum" to "ro", "slo" to "sk", "tib" to "bo", "wel" to "cy", "pom" to "pt",
        "scc" to "sr", "scr" to "hr", "ze" to "zh", "zht" to "zh", "zhe" to "zh", "iw" to "he", "in" to "id", "ji" to "yi")
    private val brazilian = setOf("pob", "pb", "ptbr", "brazilian", "brazilian portuguese", "portuguese (brazil)",
        "portuguese (brazilian)", "portuguese (br)")
    private val iso by lazy { Locale.getISOLanguages().map { aliases[it] ?: it }.distinct() }
    private val threeLetter by lazy { iso.associateBy { runCatching { Locale(it).isO3Language }.getOrDefault(it) } }
    private val englishNames by lazy { iso.associateBy { Locale(it).getDisplayLanguage(Locale.ENGLISH).lowercase() } }
    private val common = listOf("en", "es", "fr", "de", "pt", BRAZIL, "it", "hi", "ar", "ja", "ko", "zh", "ru")

    /** The code ("es", "pt-BR"), or null for none or unknown ("und"). */
    fun code(raw: String?): String? {
        val s = raw?.trim()?.lowercase()?.replace('_', '-')?.ifEmpty { null } ?: return null
        if (s in brazilian) return BRAZIL
        val parts = s.split('-')
        val base = parts[0].let { aliases[it] ?: when (it.length) {
            2 -> it.takeIf { it in iso }
            3 -> threeLetter[it]
            else -> englishNames[it]
        } } ?: return null
        return if (base == "pt" && parts.getOrNull(1) == "br") BRAZIL else base
    }
    /** "pt-BR" -> "pt". */
    fun base(code: String) = code.substringBefore('-')
    fun same(a: String?, b: String?) = code(a).let { it != null && it == code(b) }
    /** 2 for the same language, 1 for the same language from another country (Portugal's for Brazil's), else 0. */
    fun match(a: String?, b: String?): Int {
        val x = code(a) ?: return 0
        val y = code(b) ?: return 0
        return if (x == y) 2 else if (base(x) == base(y)) 1 else 0
    }
    /** "Spanish", "Portuguese (Brazil)", in the TV's language. */
    fun name(raw: String): String = (code(raw) ?: raw).let { c ->
        val l = Locale.forLanguageTag(c)
        (if (l.country.isEmpty()) l.getDisplayLanguage(Locale.getDefault()) else l.getDisplayName(Locale.getDefault()))
            .ifBlank { c }.replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }
    /** Every language, the common ones first, the rest by name. */
    val all: List<String> by lazy { common + iso.filter { it !in common && name(it) != it }.sortedBy(::name) }
}

internal fun nextSettingIndex(current: Int, size: Int, direction: Int): Int {
    require(size > 0 && direction in -1..1 && direction != 0)
    return if (current < 0) if (direction < 0) size - 1 else 0 else (current + direction + size) % size
}


class SettingsActivity : androidx.appcompat.app.AppCompatActivity() {
    @androidx.compose.material3.ExperimentalMaterial3Api
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupEdgeToEdgeDark()
        dev.alder.ui.initAlderNetworkAndCache(this)
        setContent {
            dev.alder.ui.AlderTheme {
                androidx.compose.material3.Scaffold(
                    containerColor = dev.alder.ui.AlderColors.Base,
                    topBar = {
                        androidx.compose.material3.TopAppBar(
                            title = { androidx.compose.material3.Text(getString(R.string.menu_settings)) },
                            navigationIcon = {
                                androidx.compose.material3.IconButton(onClick = ::finish) {
                                    androidx.compose.material3.Icon(
                                        Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = getString(R.string.key_back),
                                    )
                                }
                            },
                            colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                                containerColor = dev.alder.ui.AlderColors.Base,
                                titleContentColor = dev.alder.ui.AlderColors.TextPrimary,
                            ),
                        )
                    },
                ) { padding ->
                    dev.alder.ui.SettingsScreen(contentPadding = padding)
                }
            }
        }
    }
}
