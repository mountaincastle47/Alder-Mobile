package dev.alder

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.audio.AudioCapabilities
import java.util.concurrent.Executor

interface Cancellable {
    fun cancel()
}

internal data class PlaybackSource(val stream: Stream, val language: String? = null)

object StreamsResolver {
    const val TRY = 3

    fun rank(
        context: Context,
        streams: List<Stream>,
        videoId: String,
        metaId: String?,
        maxHeight: Int = 0,
        titleName: String? = null,
    ): List<Stream> {
        val prefs = context.getSharedPreferences("sources", Context.MODE_PRIVATE)
        val file = prefs.getString("file:$videoId", null)
        val binge = metaId?.let { prefs.getString("binge:$it", null) }
        val tv = Device.of(context)
        val filtered = if (Settings.disableP2P(context)) streams.filter { it.torrent == null } else streams
        return rank(
            filtered,
            tv,
            Settings.displayHeight(context),
            file,
            binge,
            maxHeight > 0,
            preference(context),
            Settings.streamSortOrder(context),
            videoId,
            titleName,
        )
    }

    internal fun episodeAccuracy(stream: Stream, videoId: String?): Int {
        if (videoId.isNullOrBlank()) return 1
        val ep = episodeNumbers(videoId) ?: return 1
        val text = "${stream.filename.orEmpty()} ${stream.description} ${stream.title}"
        val patterns = listOf(
            Regex("s(\\d{1,3})[\\s._-]*e(\\d{1,4})(?:\\s*[-–~]\\s*e?(\\d{1,4}))?", RegexOption.IGNORE_CASE),
            Regex("\\b(\\d{1,2})x(\\d{1,4})(?:\\s*[-–~]\\s*(\\d{1,4}))?\\b", RegexOption.IGNORE_CASE),
            Regex("season[\\s._-]*(\\d{1,3})[\\s._-]+episode[\\s._-]*(\\d{1,4})", RegexOption.IGNORE_CASE),
        )
        val found = mutableListOf<Triple<Int, Int, Int>>()
        for (re in patterns) {
            for (m in re.findAll(text)) {
                val s = m.groupValues[1].toIntOrNull() ?: continue
                val e1 = m.groupValues[2].toIntOrNull() ?: continue
                val e2 = m.groupValues.getOrNull(3)?.toIntOrNull()?.coerceAtLeast(e1) ?: e1
                found += Triple(s, e1, e2)
            }
        }
        if (found.isEmpty()) {
            val seasonOnly = Regex("\\b(?:season[\\s._-]*(\\d{1,2})|s(\\d{2}))\\b", RegexOption.IGNORE_CASE)
            val seasons = seasonOnly.findAll(text)
                .mapNotNull { (it.groupValues[1].ifEmpty { it.groupValues[2] }).toIntOrNull() }
                .toList()
            if (seasons.isNotEmpty() && ep.first !in seasons) return 0
            return 1
        }
        return if (found.any { (s, e1, e2) -> s == ep.first && ep.second in e1..e2 }) 2 else 0
    }

    internal fun titleAccuracy(stream: Stream, titleName: String?): Int {
        if (titleName.isNullOrBlank()) return 1
        val stopWords = setOf("the", "and", "for", "with", "from", "of", "in", "on", "at", "to", "a", "an")
        val tokens = titleName.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 && it !in stopWords }
        if (tokens.isEmpty()) return 1 // Safe for non-Latin localized titles (e.g. Korean)
        val releaseTokens = (stream.filename ?: stream.description.ifBlank { stream.title })
            .lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 }
            .toSet()
        val matches = tokens.count { it in releaseTokens }
        return when {
            matches == 0 -> 0
            matches == tokens.size || (tokens.size >= 2 && matches >= 2) -> 2
            else -> 1
        }
    }

    internal fun rank(
        streams: List<Stream>,
        tv: Device,
        displayOverride: Int,
        file: String?,
        binge: String?,
        lower: Boolean,
        prefer: (Stream) -> Int,
        sortOrder: String = "quality_size",
        videoId: String? = null,
        titleName: String? = null,
    ): List<Stream> {
        val displayHeight = if (displayOverride > 0) displayOverride else tv.height
        val indexed = streams.withIndex().toList()
        val cmp = compareByDescending<IndexedValue<Stream>> { episodeAccuracy(it.value, videoId) }
            .thenByDescending { titleAccuracy(it.value, titleName) }
            .thenBy { it.value.isSample }
            .thenByDescending { it.value.cacheTier }
            .thenBy { it.value.torrent != null && it.value.seeders == 0 }
            .thenByDescending { if (lower) it.value.height else 0 }
            .thenByDescending { file != null && it.value.filename == file }
            .thenByDescending { binge != null && it.value.bingeGroup == binge }
            .thenBy { it.value.awkward }
            .thenBy { it.value.dolbyVisionOnly && !tv.dolbyVision }
            .thenByDescending { it.value.fit(tv, displayHeight) }
            .let { base ->
                when (sortOrder) {
                    "addon_order" -> base.thenBy { it.index }
                    "size_quality" -> base
                        .thenByDescending { it.value.size }
                        .thenByDescending { prefer(it.value) }
                        .thenByDescending { if (it.value.height <= displayHeight) it.value.height else 0 }
                    "quality_smallest" -> base
                        .thenByDescending { prefer(it.value) }
                        .thenByDescending { if (it.value.height <= displayHeight) it.value.height else 0 }
                        .thenBy { if (it.value.size > 0L) it.value.size else Long.MAX_VALUE }
                    else -> base
                        .thenByDescending { prefer(it.value) }
                        .thenByDescending { if (it.value.height <= displayHeight) it.value.height else 0 }
                        .thenByDescending { it.value.size }
                }
            }
            .thenByDescending { if (it.value.torrent != null) it.value.seeders ?: 0 else 0 }
        return indexed.sortedWith(cmp).map { it.value }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun preference(context: Context): (Stream) -> Int {
        val release = Settings.release(context)
        val hdr = Settings.hdrPref(context)
        val dub = Settings.dub(context)
        val language = Settings.audioLanguage(context)
        val audio = if (Settings.decodeAudio(context)) null else AudioCapabilities.getCapabilities(context, AudioAttributes.DEFAULT, null)
        val trueHd = audio?.supportsEncoding(C.ENCODING_DOLBY_TRUEHD) == true
        val dtsHd = audio?.supportsEncoding(C.ENCODING_DTS_HD) == true
        return { s ->
            when (release) {
                "remux" -> if (s.remux) 3 else if (s.bluray) 1 else 0
                "encode" -> if (s.remux) -2 else if (s.bluray || s.web) 2 else 0
                "web" -> if (s.web && !s.remux) 2 else if (s.remux) -2 else 0
                else -> 0
            } + when (hdr) {
                "dv" -> if (s.dolbyVision) 2 else if (s.hdr) 1 else 0
                "hdr10" -> if (s.hdr) 2 else 0
                else -> 0
            } + when (dub) {
                "original" -> if (s.dubbed) -2 else 0
                "mine" -> if (s.mentions(language)) 2 else if (s.multiAudio && s.audioLanguages.isEmpty()) 1 else 0
                else -> 0
            } + if ((trueHd && s.trueHdAudio) || (dtsHd && s.dtsHdAudio)) 1 else 0
        }
    }

    fun wanted(context: Context, s: Stream, maxHeight: Int = 0): Boolean {
        if (Settings.disableP2P(context) && s.torrent != null) return false
        val limitHeight = maxHeight.takeIf { it > 0 } ?: Settings.maxHeight(context)
        val maxBytes = Settings.maxSizeGb(context) * 1_073_741_824L
        return (limitHeight == 0 || s.height == 0 || s.height <= limitHeight) &&
            (maxBytes == 0L || s.size == 0L || s.size <= maxBytes) &&
            (Settings.hdr(context) || !s.isHdr) && !s.cam
    }

    internal fun automaticLanguages(context: Context, metaId: String?): List<String> =
        if (Settings.dub(context) == "mine") languageOrder(Settings.preferredAudio(context, metaId), Settings.fallbackAudio(context))
        else emptyList()

    internal fun languageOrder(preferred: String, fallback: String): List<String> =
        if (fallback.isEmpty()) listOf(preferred) else listOf(preferred, fallback, "en").distinctBy(Languages::base)

    internal fun matchesAutomaticLanguage(stream: Stream, language: String): Boolean =
        Languages.base(language) in stream.audioLanguages ||
            (Languages.base(language) == "en" && stream.audioLanguages.isEmpty())

    internal fun playbackQueue(ranked: List<Stream>, languages: List<String>): List<PlaybackSource> =
        if (languages.isEmpty()) ranked.take(TRY).map { PlaybackSource(it) }
        else languages.flatMap { language ->
            ranked.filter { matchesAutomaticLanguage(it, language) }.map { PlaybackSource(it, language) }
        }

    /**
     * Stream add-ons for [type] and [videoId]: the active profile's [own] add-ons first, then [lent] household
     * add-ons whose transport URL and id do not match an own add-on so a lender config never shadows own settings.
     */
    internal fun mergeStreamAddons(own: List<Addon>, lent: List<Addon>, type: String, videoId: String): List<Addon> {
        val ownServing = own.filter { it.serves("stream", type, videoId) }
        val household = lent.filter { it.serves("stream", type, videoId) }.distinctBy { it.id }
        return ownServing + household.filterNot { h ->
            ownServing.any {
                (it.transportUrl.isNotEmpty() && it.transportUrl == h.transportUrl) ||
                    (it.id.isNotEmpty() && it.id == h.id)
            }
        }
    }

    internal fun resolve(
        context: Context,
        type: String,
        videoId: String,
        metaId: String,
        authKey: String?,
        maxHeight: Int = 0,
        titleName: String? = null,
        executor: Executor = Screen.pool,
        mainHandler: Handler = Handler(Looper.getMainLooper()),
        onPreferredReady: (List<PlaybackSource>) -> Unit,
        onReady: (List<PlaybackSource>) -> Unit,
        onFallback: () -> Unit
    ): Cancellable {
        val key = authKey ?: run {
            mainHandler.post(onFallback)
            return object : Cancellable { override fun cancel() {} }
        }

        var canceled = false
        var started = false
        var preferredStarted = false
        var waitingForEarlier = false
        val tv = Device.of(context)
        val languages = automaticLanguages(context, metaId)
        val eligible: (Stream) -> Boolean = { it.isVideo && it.playableOn(tv) && wanted(context, it, maxHeight) }

        val cancellable = object : Cancellable {
            override fun cancel() {
                canceled = true
            }
        }

        val lenders = Profiles.streamLenders(context)

        executor.execute {
            if (canceled) return@execute
            val res = runCatching {
                val own = Stremio.addons(key).filter { it.providesStreams }
                val lent = lenders.flatMap { lender ->
                    runCatching {
                        (Stremio.savedAddons(lender.authKey) ?: Stremio.addons(lender.authKey)).filter { it.shareable }
                    }.getOrDefault(emptyList())
                }
                mergeStreamAddons(own, lent, type, videoId)
            }

            val addons = res.getOrNull().orEmpty()
            if (addons.isEmpty()) {
                mainHandler.post { if (!canceled) onFallback() }
                return@execute
            }

            val answers = arrayOfNulls<List<Stream>>(addons.size)

            fun tryStart(allowGaps: Boolean = false) {
                if (canceled || started) return
                val pending = answers.any { it == null }
                val preferredOnly = pending && languages.isNotEmpty()
                if (preferredOnly && preferredStarted) return
                val ready = readyStreams(answers, allowGaps)
                val ranked = rank(context, ready.filter(eligible), videoId, metaId, maxHeight, titleName)
                // A known preferred-language source can start now. Fallbacks wait for every add-on.
                if (preferredOnly) {
                    val preferred = playbackQueue(ranked, languages.take(1))
                    if (preferred.isEmpty()) return
                    preferredStarted = true
                    onPreferredReady(preferred)
                    return
                }
                val best = playbackQueue(ranked, languages)
                if (best.isEmpty() && pending) return
                if (best.isEmpty()) {
                    started = true
                    onFallback()
                    return
                }
                started = true
                onReady(best)
            }

            addons.forEachIndexed { i, addon ->
                executor.execute {
                    if (canceled) return@execute
                    val streamsResult = runCatching {
                        addon.streams(type, videoId, allowTorrents = languages.isNotEmpty() && supportsTorrentPlayback)
                    }
                    mainHandler.post {
                        if (canceled) return@post
                        answers[i] = streamsResult.getOrNull()?.playable.orEmpty()
                        if (answers.all { it != null }) {
                            tryStart(allowGaps = true)
                        } else {
                            tryStart(allowGaps = false)
                            val preferred = languages.firstOrNull()
                            if (!started && !preferredStarted && !waitingForEarlier && readyStreams(answers, true).any {
                                eligible(it) && (preferred == null || matchesAutomaticLanguage(it, preferred))
                            }) {
                                waitingForEarlier = true
                                mainHandler.postDelayed({ tryStart(allowGaps = true) }, 3_500)
                            }
                        }
                    }
                }
            }
        }

        return cancellable
    }
}
