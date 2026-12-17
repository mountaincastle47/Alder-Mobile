package dev.alder

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.alder.ui.AlderTheme
import dev.alder.ui.StreamPickerSheet
import dev.alder.ui.initAlderNetworkAndCache
import dev.alder.ui.setupEdgeToEdgeDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.Locale

internal fun readyStreams(answers: Array<List<Stream>?>, allowGaps: Boolean): List<Stream> =
    (if (allowGaps) answers.asList() else answers.takeWhile { it != null }).flatMap { it.orEmpty() }

class StreamsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupEdgeToEdgeDark()
        initAlderNetworkAndCache(this)

        val key = Profiles.active(this)?.authKey ?: return finish()
        val type = intent.getStringExtra("type") ?: "movie"
        val videoId = intent.getStringExtra("videoId") ?: return finish()
        val metaId = intent.getStringExtra("id")
        val pick = intent.getBooleanExtra("pick", false) || Settings.alwaysList(this)
        val languages = StreamsResolver.automaticLanguages(this, metaId)
        if (!pick && languages.isNotEmpty()) {
            startActivity(Intent(this, PlayerActivity::class.java).putExtras(intent).apply { removeExtra("sources") })
            finish()
            return
        }

        val name = intent.getStringExtra("name") ?: ""
        val episode = intent.getStringExtra("episode") ?: intent.getStringExtra("label")?.removePrefix(name)?.trim(' ', '·')
        val forResult = intent.getBooleanExtra("forResult", false)

        setContent {
            AlderTheme {
                var streams by remember { mutableStateOf<List<Stream>>(emptyList()) }
                var loading by remember { mutableStateOf(true) }
                var error by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(videoId) {
                    loading = true
                    error = null
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val own = Stremio.addons(key)
                            val lent = Profiles.streamLenders(this@StreamsActivity).flatMap { Stremio.addons(it.authKey) }
                            val addons = StreamsResolver.mergeStreamAddons(own, lent, type, videoId)
                            val tv = Device.of(this@StreamsActivity)
                            val found = addons.flatMap { addon ->
                                runCatching { addon.streams(type, videoId, supportsTorrentPlayback).playable }.getOrDefault(emptyList())
                            }.filter { it.isVideo && it.playableOn(tv) }
                            StreamsResolver.rank(this@StreamsActivity, found, videoId, metaId, titleName = name)
                        }
                    }
                    loading = false
                    result.onSuccess { list ->
                        streams = list
                        if (list.isEmpty()) error = getString(R.string.streams_none_playable)
                    }.onFailure {
                        error = failureReason(it)
                    }
                }

                StreamPickerSheet(
                    title = name.ifBlank { getString(R.string.streams_title) },
                    subtitle = episode,
                    streams = streams,
                    loading = loading,
                    error = error,
                    onDismiss = ::finish,
                    onSelect = { selected ->
                        val prefs = getSharedPreferences("sources", MODE_PRIVATE).edit()
                        selected.filename?.let { prefs.putString("file:$videoId", it) }
                        if (metaId != null && selected.bingeGroup != null) {
                            prefs.putString("binge:$metaId", selected.bingeGroup)
                        }
                        prefs.apply()

                        val ordered = listOf(selected) + streams.filter { it !== selected }
                        val sourcesJson = JSONArray(ordered.take(10).map { it.toJson() }).toString()
                        if (forResult) {
                            setResult(
                                RESULT_OK,
                                Intent().putExtra("sources", sourcesJson),
                            )
                        } else {
                            startActivity(
                                Intent(this@StreamsActivity, PlayerActivity::class.java)
                                    .putExtras(intent)
                                    .putExtra("sources", sourcesJson)
                            )
                        }
                        finish()
                    },
                )
            }
        }
    }
}

/** In [language] by its names: it names that language, or it's multi/dual audio without naming a different one, or (English) it names none. */
internal fun streamSpeaks(s: Stream, language: String): Boolean {
    val base = Languages.base(language)
    return base in s.audioLanguages || (base == "en" && s.audioLanguages.isEmpty()) ||
        (s.multiAudio && (s.audioLanguages.isEmpty() || base == "en"))
}

/** The audio a source names, [audioLanguage] first: "Dutch", "Dutch + English", "Dutch +3". */
internal fun streamSpokenTag(s: Stream, audioLanguage: String): String? {
    val mine = Languages.base(audioLanguage)
    val codes = s.audioLanguages.sortedWith(compareBy({ it != mine }, { it != "en" }, ::languageName))
    if (codes.isEmpty() || codes == listOf("en")) return null
    return languageName(codes[0]) + when (codes.size) {
        1 -> ""
        2 -> " + " + languageName(codes[1])
        else -> " +${codes.size - 1}"
    }
}

internal fun languageName(code: String) =
    Locale(code).getDisplayLanguage(Locale.getDefault()).ifBlank { code }.replaceFirstChar { it.titlecase(Locale.getDefault()) }

/** A source's own words on one run: "Torrentio 4k  —  Night of the Living Dead 1968 2160p BluRay  ·  👤 52 💾 4.35 GB ⚙️ YTS". */
internal fun addonWords(s: Stream): String = listOf(s.title, s.description)
    .map { it.lines().map(String::trim).filter(String::isNotEmpty).joinToString("  ·  ") }
    .filter(String::isNotEmpty).joinToString("  —  ")

internal fun sourceSize(size: Long): String = when {
    size <= 0 -> "—"
    size >= 1_000_000_000 -> String.format(Locale.US, "%.1f GB", size / 1_000_000_000.0)
    else -> "${(size / 1_000_000.0).toInt()} MB"
}

internal fun sourceSummary(s: Stream): String {
    val words = "${s.filename} ${s.title} ${s.description}".lowercase()
    val release = when {
        s.remux || s.bluray -> "BluRay"
        s.web -> "WEB"
        "hdtv" in words -> "HDTV"
        "sdtv" in words -> "SDTV"
        else -> "Source"
    }
    val codec = when {
        Regex("\\bav1\\b").containsMatchIn(words) -> "AV1"
        Regex("hevc|[xh].?265").containsMatchIn(words) -> "HEVC"
        Regex("avc|[xh].?264").containsMatchIn(words) -> "AVC"
        else -> null
    }
    return listOfNotNull(release, codec, audioSummary(words)).joinToString(" · ")
}

internal fun noSourceReasons(names: List<String>, failures: Array<Throwable?>, torrents: IntArray, links: IntArray, unplayable: Int,
                             words: SourceWords = SourceWords()): List<String> {
    val linkOnly = names.indices.filter { failures[it] == null && torrents[it] == 0 && links[it] > 0 }.map { names[it] }
    return (hiddenSourceReasons(names, failures, torrents, words) + listOfNotNull(
        linkOnly.takeIf { it.isNotEmpty() }?.let { words.linksOnly(it.joinToString(", ")) },
        unplayable.takeIf { it > 0 }?.let(words::unplayable),
    )).ifEmpty { listOf(words.none()) }
}

internal fun hiddenSourceReasons(names: List<String>, failures: Array<Throwable?>, torrents: IntArray,
                                 words: SourceWords = SourceWords()): List<String> {
    val failed = names.indices.filter { failures[it] != null }.map { "${names[it]} (${words.reason(failures[it]!!)})" }
    val torrentOnly = names.indices.filter { failures[it] == null && torrents[it] > 0 }.map { names[it] }
    return listOfNotNull(
        failed.takeIf { it.isNotEmpty() }?.let { words.failed(it.joinToString(", ")) },
        torrentOnly.takeIf { it.isNotEmpty() }?.let { words.torrentsOnly(it.joinToString(", ")) },
    )
}

internal open class SourceWords {
    open fun failed(names: String) = "Couldn't get sources from $names. Try again, or check the add-on in Stremio."
    open fun torrentsOnly(names: String) =
        "$names found only torrents. A TV plays torrents through a debrid service, such as Real-Debrid, connected in the add-on's settings."
    open fun linksOnly(names: String) = "$names only has links that open in a browser or on YouTube, which Alder can't play."
    open fun unplayable(count: Int) = "$count ${if (count == 1) "source needs" else "sources need"} a video format this TV can't decode."
    open fun none() = "Your add-ons have no sources for this title."
    open fun reason(e: Throwable) = failureReason(e)
}

internal fun refusedKey(e: Throwable) = e is HttpError && (e.code == 401 || e.code == 403)

internal fun failureReason(e: Throwable): String = when {
    refusedKey(e) -> "key or sign-in refused"
    e is HttpError && e.code == 429 -> "too many requests"
    e is HttpError && e.code >= 500 -> "having problems"
    e is java.net.SocketTimeoutException -> "timed out"
    e is java.net.UnknownHostException -> "address not found"
    e is java.net.ConnectException -> "connection refused"
    e is javax.net.ssl.SSLException -> "secure connection failed"
    e is org.json.JSONException -> "not a source list"
    e is HttpError -> "HTTP ${e.code}"
    else -> "error"
}
